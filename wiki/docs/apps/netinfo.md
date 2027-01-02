# Network Info

**Pacote:** `com.arend.freedom.tools.netinfo` · **Categoria:** Coleta de informações

Mostra os detalhes de rede do celular e quem mais está na rede local: nome, fabricante, IP e MAC de cada aparelho,
com um apelido que você escolhe.

<figure markdown>
  ![Network Info](../assets/netinfo.png){ width="600" }
</figure>

## O que mostra

- **Redes conectadas:** IP local, IPv6, **gateway**, **DNS**, DNS privado, domínio e MTU de cada
  interface (Wi-Fi, dados móveis, Ethernet, VPN). Atualiza sozinho quando a rede muda.
- **IP público:** IPv4 e IPv6, por HTTPS, consultado **só quando você toca no botão**.
- **Aparelhos na rede:** toque em **Procurar**. **Parar** encerra na hora e mantém a lista.

O IP público é o único recurso que usa a internet. O resto é tudo local, inclusive a lista de fabricantes, que vem
dentro do app.

## Os aparelhos

| Campo | De onde vem |
|---|---|
| **Nome** | do DNS da rede (em geral, o roteador) ou do próprio aparelho, por mDNS ou NetBIOS |
| **Fabricante** | do começo do MAC (OUI), pelo registro do IEEE. É quem fez a placa de rede, nem sempre a marca do aparelho |
| **IP** e **MAC** | da rede |
| **Resposta** | quantos milissegundos ele levou para responder. **—** quer dizer que está na rede, mas ignora ping e conexões |

O Android não informa a força do sinal Wi-Fi dos outros aparelhos: só o roteador sabe.

Toque num aparelho para ver os detalhes. **Copiar lista** copia os que estão aparecendo.

### Busca e filtros

<figure markdown>
  ![Busca e filtros](../assets/netinfo-filtros.png){ width="600" }
</figure>

- **Busca:** digite parte do nome, do apelido, do fabricante, do IP ou do MAC. O MAC pode ir com ou sem os dois-pontos, e
  acentos e maiúsculas não importam.
- **Filtros:** toque num tipo para ver só ele, ou em vários para somar. O número é quantos foram encontrados. **Todos**
  volta à lista inteira.

Nenhum aparelho informa o que é, então o **tipo é um palpite**, nesta ordem: o apelido, o nome na rede e o fabricante. Um
aparelho de MAC aleatório sem outra pista conta como celular. Marcas que fazem de tudo, como Samsung e Apple, não bastam
para saber, e aí ele fica em **Não identificado**.

Se o palpite estiver errado, dê um apelido que diga o que é: “**Câmera** da garagem” vira câmera, “**TV** da sala” vira TV.

### MAC aleatório

Celulares e computadores recentes costumam **inventar** um MAC para cada rede, para não serem rastreados. O app
marca esses aparelhos com **MAC ALEATÓRIO**. O endereço pode mudar, então não serve como identidade fixa nem revela
o fabricante.

Dá para reconhecer pelo segundo dígito do MAC: **2, 6, A ou E** (por exemplo, `DA:3B:…`). Máquinas virtuais e alguns
roteadores também usam endereços assim.

## Apelidos

Toque num aparelho, escreva o apelido e toque em **Salvar**. Ele fica só neste celular e aparece nas próximas buscas,
mesmo que o IP mude. O app reconhece o aparelho assim:

- **MAC de fábrica:** pelo MAC.
- **MAC aleatório:** pelo nome do aparelho na rede. Se ele não informa um nome, o apelido vale até o MAC mudar.
- **Sem MAC e sem nome:** não dá para salvar, porque nada diferencia o aparelho dos outros.

Se você mudar o nome de um aparelho com MAC aleatório, dê o apelido de novo. Dois aparelhos de MAC aleatório com o mesmo
nome dividem o apelido.

## Problemas comuns

- **O Android avisa que o app foi feito para uma versão mais antiga:** é esperado no Android 14 ou mais novo. Desde o
  Android 13, só apps feitos para o Android 12 ou anterior podem ver os MACs da rede sem root, então o Network Info se
  declara assim de propósito. Toque em **Mais detalhes** e em **Instalar mesmo assim**.
- **Nenhum MAC aparece:** alguns celulares bloqueiam esse acesso mesmo assim. A busca continua funcionando, sem o MAC
  e o fabricante. O MAC do próprio celular nunca aparece, porque o Android não informa.
- **Falta um aparelho:** acenda a tela dele e procure só o IP dele, por exemplo `192.168.0.35`. Se ainda assim não
  aparecer, veja se os dois estão na mesma rede e se o roteador tem a opção **isolamento de AP** (ou *isolamento de
  clientes*) ligada: ela impede que os aparelhos se vejam. Redes de convidados costumam vir com ela ligada.
- **A busca demora:** ela passa por toda a faixa da rede e depois insiste com quem não respondeu. Em redes grandes, digite uma faixa menor.

!!! note
    Procure apenas em redes suas ou que você tenha permissão para testar.
