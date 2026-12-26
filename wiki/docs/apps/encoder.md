# Encoder/Decoder

**Pacote:** `com.arend.freedom.tools.encoder` · **Categoria:** Utilitários

Codifica e decodifica texto em vários formatos e lê tokens JWT. **Offline**, sem permissão de internet.

<figure markdown>
  ![Encoder/Decoder](../assets/encoder.png){ width="460" }
</figure>

## Formatos

- **Base64** (normal e seguro para URL)
- **Hex**
- **URL** (percent-encoding)
- **ROT13**, ou qualquer deslocamento de **1 a 25**

O resultado aparece na hora, nos dois sentidos.

## JWT

Cola um token **JWT** e o app mostra o **cabeçalho**, o **conteúdo**, as **datas** e a **assinatura**.

!!! note
    O app **não verifica** a assinatura do JWT — só decodifica e exibe o conteúdo.

## Encadear

**Usar como entrada** joga o resultado de volta na entrada, para desfazer **várias camadas** em
sequência (ex.: Base64 de um Hex). O que não é texto legível aparece em hex.

O app também entra no menu **Compartilhar** de texto de outros apps.
