# Wi-Fi Scanner

**Pacote:** `com.arend.freedom.tools.wifi` · **Categoria:** Redes sem fio

Mostra as redes Wi-Fi por perto: nome, fabricante do roteador, canal, banda, segurança e força do sinal. Destaca as
redes **abertas** ou com **segurança fraca** e explica o motivo.

O app **só observa**: não conecta em nenhuma rede, não testa senhas e não tem permissão de internet.

<figure markdown>
  ![Wi-Fi Scanner](../assets/wifi.png){ width="600" }
</figure>

## Como usar

1. Toque em **Procurar** e libere a localização.
2. A lista vai do sinal **mais forte** para o mais fraco.
3. Use os botões para filtrar por **banda** (2.4, 5 ou 6 GHz) e por **segurança**.
4. Toque numa rede para ver todos os detalhes.

A mesma rede pode aparecer mais de uma vez: cada linha é um **ponto de acesso**, e um roteador costuma ter um por
banda. Repetidores e redes mesh têm os seus próprios.

**Parar** encerra a busca e mantém a lista. Sair do app também encerra.

## De quanto em quanto tempo atualiza

- **A rede em que você está conectado:** a cada segundo.
- **As outras:** a cada 31 segundos. Desde o Android 9, um app só pode fazer **4 buscas a cada 2 minutos**.

No Android 10 ou mais novo dá para desligar esse limite: em **Opções do desenvolvedor**, desative **Limitação da busca
por Wi-Fi** (o nome varia conforme o celular). O app percebe na próxima busca e passa a atualizar a cada 5 segundos.
Isso gasta mais bateria, então ligue de novo quando terminar.

Uma rede que não é ouvida há mais de 70 segundos vai para o fim da lista.

## Segurança

| Tipo | O que significa |
|---|---|
| **ABERTA** | sem senha e sem criptografia. Quem está por perto pode captar o que o site ou app não protege por conta própria |
| **WEP · FRACA** | quebrada desde os anos 2000. Trate como uma rede aberta |
| **WPA · FRACA**, **WPA2 TKIP · FRACA** | usam TKIP, com falhas conhecidas e já aposentado |
| **WPA/WPA2** | aceita WPA2, mas também o WPA antigo |
| **WPA2** | segura com uma senha longa |
| **WPA2/WPA3** | aparelhos novos usam WPA3, os outros usam WPA2 |
| **WPA3** | a mais atual |
| **OWE** | sem senha, mas criptografada |
| **Enterprise** | cada pessoa tem o próprio login, como em empresas e universidades |

**ABERTA (com opção OWE)** é uma rede aberta que leva os aparelhos com suporte a OWE para uma versão criptografada.

Uma rede WPA2/WPA3 aparece nos dois filtros. O filtro **WPA3** também inclui a OWE, que faz parte da mesma geração.

### Se a rede for sua

- Use **WPA3** ou **WPA2 com AES**, e uma senha longa.
- Desligue o **WPS** se não usa: a conexão pelo PIN tem uma falha conhecida. O app avisa quando ele está ligado.

### Se você precisa usar uma rede aberta

Prefira sites com HTTPS, evite dados sensíveis ou use uma VPN. A página de login que aparece em hotéis e cafés **não**
criptografa a conexão.

## Sinal e distância

O sinal é medido em **dBm** e é sempre negativo: quanto mais perto de zero, mais forte.

| Sinal | Em geral |
|---|---|
| -50 dBm ou mais | excelente |
| -60 dBm | bom |
| -70 dBm | razoável |
| -80 dBm ou menos | fraco, com falhas |

A **distância** (muito perto, perto, média, longe) é uma estimativa. Ela desconta a frequência, porque 5 e 6 GHz chegam
mais fracos que 2.4 GHz à mesma distância. Paredes e a potência do roteador mudam muito o resultado, por isso o app não
mostra metros.

## BSSID e fabricante

O **BSSID** é o MAC do ponto de acesso. O começo dele (**OUI**) mostra quem fez o equipamento, pelo registro do IEEE. A
lista vem dentro do app.

Roteadores que anunciam várias redes **inventam** BSSIDs para as extras, em geral mudando só um detalhe do próprio. Nesse
caso o app desfaz a mudança e mostra o fabricante como **provável**.

## Por que pede localização

As redes em volta podem revelar onde você está. Por isso o Android só entrega a lista a um app com a **localização
exata** permitida, e com a localização do celular **ligada**. A permissão de "dispositivos Wi-Fi próximos", do Android
13, não substitui essa.

O app não usa nem guarda a sua localização e, sem permissão de internet, não tem como enviá-la.

## Problemas comuns

- **Nenhuma rede aparece:** confira se a localização do celular está ligada e se a permissão é a **exata**, não a
  aproximada.
- **Nenhuma rede de 5 ou 6 GHz aparece:** o celular precisa ter suporte à banda.
- **"O Android recusou esta leitura":** houve buscas demais em pouco tempo. O app tenta de novo sozinho.
- **"(rede oculta)":** a rede não anuncia o nome, mas o resto aparece normalmente.
