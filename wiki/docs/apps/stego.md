# Steganography (Esteganografia)

**Pacote:** `com.arend.freedom.tools.stego` · **Categoria:** Coleta de informações

**Esconde** um arquivo ou uma mensagem dentro de uma imagem ou de um áudio, protegido por senha, e
**extrai** de volta. Tudo **offline**.

<figure markdown>
  ![Esteganografia](../assets/stego.png){ width="300" }
</figure>

## Como funciona

- **Esconder:** escolha a imagem (JPEG, PNG, WebP, HEIC… o resultado é salvo como **PNG**) ou o áudio
  **WAV**, o segredo (arquivo ou texto) e uma senha. O app mostra **quanto cabe** em cada arquivo.
- **Extrair:** abra o arquivo que recebeu, informe a senha e recupere o segredo.

O segredo é **comprimido**, **criptografado** (AES-256-GCM, chave derivada por PBKDF2) e espalhado
pelos bits menos importantes (LSB) dos pixels ou das amostras de áudio.

Também aparece no **Compartilhar** da galeria, pronto para extrair.

!!! warning "Formato próprio"
    Não abre arquivos do `steghide`, nem o `steghide` abre os arquivos feitos aqui.

!!! note
    Salvar como JPEG destruiria os dados escondidos (compressão com perdas), por isso a saída é sempre
    PNG (imagem) ou WAV (áudio).
