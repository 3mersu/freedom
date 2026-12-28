#!/usr/bin/env bash
# Starts real OpenVPN servers on this computer, one per case, for LiveServerTest. Needs root, openvpn and python3.
#   sudo tools/vpn/test-servers.sh /tmp/ovpn
#   FREEDOM_OVPN=/tmp/ovpn ./gradlew :tools:vpn:testDebugUnitTest --tests '*LiveServerTest'
#   sudo tools/vpn/test-servers.sh /tmp/ovpn stop
set -euo pipefail
mkdir -p "$1"; cd "$1"
if [ "${2:-}" = stop ]; then
  for p in *.pid; do kill "$(cat "$p")" 2>/dev/null || true; rm -f "$p"; done
  exit
fi

ca() { openssl req -x509 -newkey rsa:2048 -nodes -keyout "$1.key" -out "$1.crt" -days 30 -subj "/CN=$1" 2>/dev/null; }
cert() { # name, use, type of key
  openssl req -newkey "${3:-rsa:2048}" ${4:+-pkeyopt "$4"} -nodes -keyout "$1.key" -out "$1.csr" -subj "/CN=$1" 2>/dev/null
  openssl x509 -req -in "$1.csr" -CA ca.crt -CAkey ca.key -CAcreateserial -days 30 -out "$1.crt" \
    -extfile <(printf 'basicConstraints=CA:FALSE\nkeyUsage=digitalSignature,keyEncipherment\nextendedKeyUsage=%s\n' "$2") 2>/dev/null
}
ca ca; ca other
cert server serverAuth; cert client clientAuth; cert ec clientAuth ec ec_paramgen_curve:prime256v1
# The older formats of private key.
openssl rsa -in client.key -traditional -out client-old.key 2>/dev/null
openssl ec -in ec.key -out ec-old.key 2>/dev/null
openvpn --genkey secret ta.key; openvpn --genkey secret ta2.key
openvpn --genkey tls-crypt-v2-server v2s.key
openvpn --tls-crypt-v2 v2s.key --genkey tls-crypt-v2-client v2c.key
printf '#!/bin/sh\n[ "$(tail -1 "$1")" = right ]\n' > login.sh; chmod +x login.sh

n=0
server() { # name, protocol, options
  n=$((n + 1)); local name=$1 proto=$2; shift 2
  printf '%s\n' "port $((11940 + n))" "proto $proto" "dev tun-t$n" "ca ca.crt" "cert ${CERT:-server}.crt" "key ${CERT:-server}.key" "dh none" \
    "server 10.99.$n.0 255.255.255.0" 'push "route 10.10.0.0 255.255.0.0"' 'push "dhcp-option DNS 10.99.0.1"' "keepalive 2 20" "verb 4" "$@" > "$name.conf"
  openvpn --cd "$PWD" --config "$name.conf" --daemon --writepid "$name.pid" --log "$name.log"
}
client() { # name, port, protocol, certificate, options
  local name=$1 port=$2 proto=$3 cert=$4; shift 4
  { printf '%s\n' client "dev tun" "proto $proto" "remote 127.0.0.1 $port" nobind "remote-cert-tls server" "$@"
    printf '<ca>\n%s\n</ca>\n<cert>\n%s\n</cert>\n<key>\n%s\n</key>\n' "$(cat "${CA:-ca}.crt")" "$(cat "${cert%-old}.crt")" "$(cat "$cert.key")"
  } > "$name.ovpn"
}
block() { printf '<%s>\n%s\n</%s>' "$1" "$(cat "$2")" "$1"; }

server cbc udp "topology subnet" "cipher AES-256-CBC" "data-ciphers AES-256-CBC" "auth SHA512" "tls-auth ta.key 0"
client cbc 11941 udp client "cipher AES-256-CBC" "auth SHA512" "key-direction 1" "$(block tls-auth ta.key)"
client wrong-key 11941 udp client "cipher AES-256-CBC" "auth SHA512" "key-direction 1" "$(block tls-auth ta2.key)"
CA=other client wrong-ca 11941 udp client "cipher AES-256-CBC" "auth SHA512" "key-direction 1" "$(block tls-auth ta.key)"

server tcp tcp-server "topology subnet" "tls-crypt ta.key"
client tcp 11942 tcp client-old "$(block tls-crypt ta.key)"

server v2 udp "topology subnet" "tls-crypt-v2 v2s.key force-cookie" "data-ciphers CHACHA20-POLY1305"
client v2 11943 udp ec-old "data-ciphers CHACHA20-POLY1305" "$(block tls-crypt-v2 v2c.key)"

server password udp "topology net30" "comp-lzo no" 'push "comp-lzo no"' "data-ciphers AES-128-CBC" "script-security 2" "auth-user-pass-verify ./login.sh via-file" "tls-version-max 1.2"
client password 11944 udp client "cipher AES-128-CBC" auth-user-pass "comp-lzo no"

server reneg udp "topology subnet" "reneg-sec 6" "tls-crypt ta.key"
client reneg 11945 udp client "$(block tls-crypt ta.key)"

CERT=client server not-a-server udp "topology subnet"
client not-a-server 11946 udp client

# 20% of the packets of this one get lost in each direction.
server lossy udp "topology subnet" "reneg-sec 10"
client lossy 12947 udp client
cat > lossy.py <<'P'
import random, select, socket
a = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); a.bind(("127.0.0.1", 12947))
b = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); b.connect(("127.0.0.1", 11947))
client = None
while True:
    for s in select.select([a, b], [], [])[0]:
        try:
            if s is a:
                data, client = a.recvfrom(65536)
                if random.random() > 0.2: b.send(data)
            else:
                data = b.recv(65536)
                if client and random.random() > 0.2: a.sendto(data, client)
        except OSError: pass
P
nohup python3 -I lossy.py > /dev/null 2>&1 & echo $! > lossy-proxy.pid
sleep 1; chmod a+r ./*.ovpn
