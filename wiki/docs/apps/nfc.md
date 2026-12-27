# NFC Tools

**Pacote:** `com.arend.freedom.tools.nfc` · **Categoria:** Redes sem fio

Lê, grava, apaga e bloqueia **tags NFC**: cartões, adesivos e chaveiros. Funciona offline e precisa de um
celular com NFC ligado.

<figure markdown>
  ![NFC Tools](../assets/nfc.png){ width="600" }
</figure>

## Ler

Com o app aberto em **Ler**, encoste a tag na parte de trás do celular. Aparecem:

- **Tag:** modelo, fabricante, UID, tecnologias e valores técnicos, como ATQA e SAK.
- **Conteúdo (NDEF):** formato, espaço usado e total, se é **gravável** e se é **bloqueável**.
- **Registros:** cada um interpretado (texto, link, contato, Wi-Fi, app) e também em bytes, como está na tag.

Links só abrem se você tocar em **Abrir**. Toque numa caixa para copiar o conteúdo dela.

### Memória bruta

Marque **Ler também a memória bruta** antes de encostar a tag, e mantenha ela parada até o fim.

| Tag | O que é lido |
|---|---|
| NTAG e MIFARE Ultralight | todas as páginas, de 4 bytes cada |
| MIFARE Classic | os setores que abrem com as chaves públicas de fábrica |
| Outras | não há leitura de memória |

O que a tag não mostra aparece como `??`. As senhas da própria tag nunca são reveladas: no lugar delas vêm
zeros.

## Gravar

1. Escolha **Texto**, **Link**, **Contato** ou **Wi-Fi** e preencha.
2. Toque em **Gravar**.
3. Encoste a tag. O conteúdo anterior é **substituído**, e o app lê de novo para conferir.

**Apagar** deixa a tag vazia, pronta para outra gravação. Cada toque no botão vale para **uma** tag, e sair do
app cancela a gravação pendente.

| Modelo comum | Espaço |
|---|---|
| NTAG213 | 144 bytes |
| NTAG215 | 504 bytes |
| NTAG216 | 888 bytes |

Uma pequena parte desse espaço é usada pela própria formatação, então o app mostra um total um pouco menor.

!!! note
    Quem encostar um celular na tag consegue ler tudo, inclusive a senha do Wi-Fi.

## Bloquear

Deixa a tag **somente leitura**, com o conteúdo que estiver nela. Serve para tags em lugares públicos, que
qualquer pessoa poderia regravar.

!!! danger "Não dá para desfazer"
    Uma tag bloqueada nunca mais pode ser gravada nem apagada, por nenhum app. Confira o conteúdo em **Ler**
    antes de bloquear.

## Problemas comuns

- **Nada acontece ao encostar:** a antena fica em lugares diferentes em cada celular. Mova a tag devagar
  pela parte de trás e tire capas grossas ou de metal.
- **MIFARE Classic só mostra o UID:** o chip NFC de alguns celulares não conversa com esses cartões. É um
  limite do aparelho, não do cartão.
- **A gravação falhou:** a tag se moveu. O conteúdo pode ter ficado incompleto; grave de novo.
- **Cartões de banco, transporte e crachás:** aparecem os dados técnicos, mas o conteúdo é protegido e não
  pode ser gravado.
