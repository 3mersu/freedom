# Netcat

**Pacote:** `com.arend.freedom.tools.netcat` · **Categoria:** Rede

Um **netcat** no celular, sem root. Serve para **receber um reverse shell** em um CTF e para trocar dados
com um host por **TCP ou UDP**, com sockets diretos em Kotlin — sem `Runtime.exec` e sem binários externos.

## Modo Escutar (reverse shell)

É o equivalente ao `nc -lvp PORTA`.

1. Deixe em **Escutar** e escolha a **porta** (3333 por padrão).
2. Toque em **Iniciar**. O log mostra `Escutando em 0.0.0.0:3333` e os **endereços** em que o celular está
   acessível (Wi-Fi, dados, e o IP da [VPN](vpn.md), se estiver conectada). Use esse IP como `LHOST`.
3. Dispare o reverse shell na máquina alvo apontando para o seu IP e a porta.
4. Quando a conexão chega, o log mostra **de onde veio** (host e porta) e a saída do shell. Digite um comando
   no campo **Enviar** para mandar de volta.

!!! tip "A conexão continua quando você troca de app"
    A escuta roda em **primeiro plano**, com uma notificação fixa. Então dá para deixar o Netcat escutando e
    ir ao **navegador** disparar o reverse shell: o Android **não mata** a conexão ao trocar de app, mesmo em
    celulares com pouca memória. Para parar, use o botão **Parar** no app ou na notificação.

## Modo Cliente

1. Toque em **Cliente** e escolha **TCP** ou **UDP**.
2. Digite o **host** e a **porta** e toque em **Conectar**.
3. Troque dados pelo campo **Enviar**. A quebra de linha (**LF**, **CRLF** ou nenhuma) é escolhida ali do lado —
   shells normalmente esperam **LF**.

## Limitações

- **Portas abaixo de 1024 exigem root**, que o Freedom nunca usa. Use uma **porta alta** (como 3333); o app
  avisa se a porta for privilegiada ou já estiver em uso.
- **UDP não tem conexão**: não há confirmação de que o outro lado recebeu ou existe.
- O shell é de **linha de comando** (sem TTY completo): comandos interativos como `sudo`, `ssh` ou editores de
  tela cheia têm suporte limitado no Android. Para um shell melhor, estabilize com `python -c 'import pty; pty.spawn("/bin/bash")'`
  do outro lado.

## Quando algo falha

| Mensagem | O que fazer |
|---|---|
| A porta X exige root | Use uma porta de 1024 ou maior, como 3333. |
| A porta X já está em uso | Outra coisa está escutando ali. Troque de porta ou pare o que está usando. |
| A conexão foi recusada | Não há nada escutando no host/porta. Confira o alvo. |
| Não foi possível encontrar esse host | Confira o nome/IP e a rede (ou a VPN, num CTF). |
| A rede ou o host está inacessível | Sem rota até o alvo. Confira a rede ou a VPN. |

O **log da conexão** guarda cada passo e os dois lados da conversa. Toque em **Parar** para encerrar.

!!! warning
    Use só para **escutar e conectar** em aparelhos e servidores seus, ou em alvos que você tem **autorização**
    para testar, como as máquinas de CTF.
