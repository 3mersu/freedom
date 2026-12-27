# Bluetooth Scanner

**Pacote:** `com.arend.freedom.tools.bluetooth` · **Categoria:** Redes sem fio

Mostra os aparelhos **Bluetooth clássico** e **BLE** (Bluetooth de baixo consumo) por perto: fones, relógios,
TVs, celulares, rastreadores, sensores. O app **só escuta**: não conecta nem pareia, e não tem permissão de
internet.

<figure markdown>
  ![Bluetooth Scanner](../assets/bluetooth.png){ width="600" }
</figure>

## Como usar

1. Toque em **Procurar** e libere o que o Android pedir.
2. A lista vai do sinal **mais forte** para o mais fraco e se atualiza a cada segundo.
3. Toque num aparelho para ver tudo sobre ele, com o sinal ao vivo.

**Atualizar** esvazia a lista e continua procurando: só volta quem ainda está por perto. **Parar** encerra a
busca e mantém a lista. Sair do app também encerra.

## O sinal

É medido em **dBm** e é sempre negativo: quanto mais perto de zero, mais forte.

| Sinal | Em geral |
|---|---|
| -40 dBm ou mais | encostado ou muito perto |
| -60 dBm | no mesmo cômodo |
| -80 dBm | longe ou atrás de paredes |
| -95 dBm | quase fora de alcance |

Para achar um aparelho, abra a tela dele e ande devagar: o número sobe quando você chega perto. Paredes, o corpo
e a potência do aparelho mudam o valor, então ele não serve como medida de distância.

Aparelhos BLE costumam atualizar o sinal várias vezes por segundo; os clássicos, a cada 15 segundos ou mais. Quem
não é ouvido há 30 segundos vai para o fim da lista.

## O que aparece

- **Tipo:** clássico, BLE ou os dois.
- **Fabricante (MAC):** o dono do prefixo do endereço no registro do IEEE. A lista vem dentro do app.
- **Anuncia:** a empresa indicada nos dados do anúncio. Pode ser só a dona do formato: qualquer iBeacon, por
  exemplo, indica a Apple.
- **Classe:** a categoria que os aparelhos clássicos informam (telefone, áudio/vídeo, computador…).
- **Serviços anunciados:** os UUIDs, com o nome quando é um serviço padrão. Nos clássicos, só aparecem os que o
  Android já conhecia, porque perguntar ao aparelho exigiria conectar nele.
- **Último anúncio** (BLE): cada campo interpretado, os dados do fabricante e dos serviços, e os **bytes brutos**
  como chegaram.

Toque numa caixa para copiar o conteúdo dela.

### Endereço aleatório

Muitos aparelhos BLE, principalmente celulares, usam um endereço **aleatório** para não serem rastreados. Ele não
revela o fabricante. Os que **mudam** trocam de tempos em tempos, e o mesmo aparelho aparece de novo como se fosse
outro.

O Android só informa se o endereço é aleatório a partir da versão 15. Antes disso o app deduz: se ninguém registrou
o prefixo, considera aleatório.

## Por que pede localização

O Android exige a **localização exata**, e a localização do celular **ligada**, para entregar os resultados de uma
busca Bluetooth, porque os aparelhos em volta podem revelar onde você está. No Android 12 ou mais novo ele também pede
a permissão de **dispositivos próximos**.

Existe um modo sem localização, mas nele o Android **esconde** parte dos aparelhos, como os beacons. O app prefere
mostrar tudo. Ele não usa nem guarda a sua localização.

## Problemas comuns

- **Um aparelho não aparece:** ele precisa estar se anunciando. Fones e caixas de som clássicos em geral só
  aparecem em modo de pareamento, e muitos aparelhos somem quando já estão conectados a outro.
- **Os BLE demoram a aparecer depois de várias buscas:** o Android limita as buscas seguidas. O app espera o tempo
  necessário e continua sozinho.
- **O som do fone Bluetooth falha durante a busca:** a busca divide o rádio com o fone. Toque em **Parar**.
