# VPN Client

**Pacote:** `com.arend.freedom.tools.vpn` · **Categoria:** Rede

Conecta o celular em servidores **OpenVPN** usando um arquivo `.ovpn`, sem root. Serve para o TryHackMe e para outras
VPNs que entregam um `.ovpn`.

<figure markdown>
  ![VPN Client](../assets/vpn.png){ width="800" }
</figure>

## Conectar no TryHackMe

1. No navegador, entre na sua conta e abra [tryhackme.com/access](https://tryhackme.com/access).
2. Escolha o servidor e baixe o arquivo de configuração do OpenVPN.
3. No VPN Client, toque em **Importar .ovpn** e escolha o arquivo baixado.
4. Toque em **Conectar** e aceite o pedido do Android.
5. Quando aparecer **Conectado**, inicie a máquina da sala e acesse o IP dela pelo navegador, pelo
   [Port Scanner](portscanner.md) ou pelo Termux.

O número grande é o **seu IP na VPN**. Toque nele para copiar. É o endereço que a máquina da sala enxerga, usado como
`LHOST`.

!!! warning "O arquivo é a sua chave"
    Quem tem o `.ovpn` consegue entrar na VPN como se fosse você. Não envie para ninguém e não publique.

## O que passa pela VPN

Só as redes que o servidor informa, que aparecem em **Redes**. O resto da internet continua pela sua conexão normal. Se
o servidor ou o arquivo pedir todo o tráfego (`redirect-gateway`), aparece **todo o tráfego**.

A VPN continua ligada com o app fechado. Para desligar, use o botão da notificação ou o do app. Se a rede mudar, por
exemplo do Wi-Fi para os dados móveis, o app conecta de novo sozinho.

O Android só permite **uma VPN por vez**: ligar esta desliga a outra.

## Quando não conecta

| Mensagem | O que fazer |
|---|---|
| O servidor não respondeu | Troque de rede (algumas bloqueiam VPN) ou baixe o `.ovpn` de novo. |
| O servidor recusou a conexão | O certificado pode ter vencido. Gere e baixe um arquivo novo no site. |
| O servidor parou de responder | O mesmo arquivo pode estar em uso em outro aparelho, como o PC. Desconecte lá. |
| O certificado do servidor não confere | Confira a data do celular e baixe o arquivo de novo. O app não conecta por segurança. |
| O Android não criou a VPN | Aceite o pedido de conexão e desligue outra VPN que esteja como sempre ativa. |

O **Registro da conexão**, no fim da tela, mostra cada passo. Ele não guarda chaves nem senhas, mas tem endereços da
VPN.

## O que é suportado

- UDP e TCP, vários servidores no mesmo arquivo, IPv4 e IPv6 dentro da VPN.
- Certificado, usuário e senha, ou os dois.
- `tls-auth`, `tls-crypt` e `tls-crypt-v2`, com TLS 1.2 ou 1.3.
- AES-GCM e AES-CBC de 128, 192 e 256 bits, e ChaCha20-Poly1305 a partir do Android 9.
- `route-nopull` e `pull-filter`, para decidir no arquivo o que aceitar do servidor.

**Não é suportado:** modo `tap`, dados comprimidos, chave particular com senha, proxy, cifras antigas como Blowfish, e
arquivos que apontam para outros (`ca ca.crt`). Nesse último caso, use um `.ovpn` com tudo dentro.

Comandos do arquivo que rodam programas, como `up` e `down`, são ignorados.

## Privacidade

- Os perfis ficam só na área privada do app e fora dos backups. **Excluir** apaga o perfil e a senha salva.
- A senha só é guardada se você marcar **Salvar neste celular**.
- O app só confia no certificado que vem no arquivo e só fala com o servidor escrito nele.

## Para quem desenvolve

O protocolo está no pacote `engine`, em Kotlin e sem código nativo. `tools/vpn/test-servers.sh` liga servidores OpenVPN
de verdade no computador, e o teste `LiveServerTest` conecta neles.
