# Network Info

**Pacote:** `com.arend.freedom.tools.netinfo` · **Categoria:** Coleta de informações

Mostra os detalhes de rede do aparelho e encontra os outros dispositivos na rede local.

<figure markdown>
  ![Network Info](../assets/netinfo.png){ width="300" }
</figure>

## O que mostra

- **Redes conectadas:** IP local, IPv6, **gateway**, **DNS**, DNS privado, domínio e MTU de cada
  interface (Wi-Fi, dados móveis, Ethernet, VPN). Atualiza sozinho quando a rede muda.
- **IP público:** IPv4 e IPv6, por HTTPS, consultado **só quando você toca no botão**.
- **Aparelhos na rede:** procura quem responde na faixa local (ping e conexões TCP, sem root), com
  progresso em tempo real e o nome quando a rede informa. Botão **Parar** imediato.

## Dicas

- A descoberta de aparelhos varre a faixa da sua sub-rede local; em redes grandes pode demorar.
- O IP público é o único recurso que usa a internet; o resto é tudo local.

!!! note
    Sem root não dá pra fazer ARP scan nem modo monitor. A descoberta usa ping e portas TCP comuns.
