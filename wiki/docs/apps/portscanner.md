# Port Scanner

**Pacote:** `com.arend.freedom.tools.portscanner` · **Categoria:** Coleta de informações

Encontra portas **TCP e UDP** abertas em um host ou IP, com sockets diretos em Kotlin — sem root, sem
`Runtime.exec` e sem binários externos.

<figure markdown>
  ![Port Scanner ao vivo](../assets/portscanner-ao-vivo.png){ width="280" }
  ![Port Scanner concluído](../assets/portscanner-concluido.png){ width="280" }
</figure>

## Como usar

1. Digite o **host** ou **IP**.
2. Escolha o conjunto de portas:
   - **comuns**, **1–1000**, **todas**, ou
   - uma lista própria, como `22,80,8000-8100`.
3. Ajuste, se quiser, o número de **conexões simultâneas** e o **tempo limite**.
4. Toque em iniciar. O log mostra, em tempo real, cada porta aberta e o **serviço comum** dela.

O botão **Parar** interrompe na hora, e girar a tela não cancela o scan.

!!! tip
    Mais conexões simultâneas = scan mais rápido, mas pode sobrecarregar redes fracas. Se muitos
    resultados vierem como "fechado" por engano, aumente o tempo limite.

## Backend Termux (nmap)

O Port Scanner tem dois motores. O padrão é o scanner de sockets em Kotlin acima. Marcando
**Utilizar Termux**, a varredura passa a rodar o **nmap** de verdade, pelo [Termux](terminal.md) —
o app monta o comando, o Termux executa e o app formata a saída de volta.

**O que o nmap acrescenta** (além do alcance de sockets puros):

- **Detecção de serviço e versão (`-sV`)**: em vez de adivinhar o serviço pela porta, o nmap
  conversa com ele e identifica o programa e a versão (ex.: `OpenSSH 8.9p1`, `nginx 1.18.0`).
- **Scripts NSE**: o motor de scripts do nmap abre banners, checagens de vulnerabilidade e
  enumeração — coisa que socket nenhum faz sozinho.
- **Varredura UDP de verdade (`-sU`)**: sondas por protocolo e leitura das respostas ICMP,
  bem mais confiável que o "sem resposta" do scanner nativo.

O Freedom usa a varredura *connect* (`-sT`), que não precisa de root. Varreduras por raw socket
(SYN `-sS`) e detecção de sistema operacional (`-O`) exigem root e ficam de fora.

### Como ligar

1. Marque **Utilizar Termux**. Se o Termux já estiver instalado, a opção já vem marcada.
2. **Sem o Termux?** O Freedom mostra um aviso e abre a página de instalação (F-Droid). Instale,
   abra o Termux uma vez e volte.
3. **Primeira vez:** o Freedom pede permissão para rodar comandos no Termux e, com o seu
   consentimento, roda `pkg install nmap` para instalar a ferramenta. Nada é instalado sem você
   confirmar.
4. Toque em **Iniciar**. A varredura roda em **segundo plano** com uma notificação (foreground
   service), então pode sair do app sem perder o resultado. O **Parar** encerra a varredura.

!!! note "Conectar o Termux uma vez"
    Para o Freedom falar com o Termux, ele precisa de `allow-external-apps=true`. No Termux rode:
    `echo allow-external-apps=true >> ~/.termux/termux.properties && termux-reload-settings`.
    Instale o Termux pelo **F-Droid** ou **GitHub** — a versão da Play Store é antiga e não
    suporta esse recurso.
