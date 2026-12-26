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
