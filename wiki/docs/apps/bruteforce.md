# Bruteforce (Zip/Rar)

**Pacote:** `com.arend.freedom.tools.bruteforce` · **Categoria:** Ataques de senha

Recupera a senha de arquivos **ZIP** (ZipCrypto) e **RAR5** **seus**, offline.

!!! warning "Só nos seus arquivos"
    Use apenas em arquivos que são seus ou para os quais você tem autorização.

## Como funciona

Leitura binária direta, sem `Runtime.exec` e sem bibliotecas externas:

- **ZIP:** valida pelo *check byte* do cabeçalho local (CRC-32) e confirma por CRC.
- **RAR5:** verifica pelo valor de conferência de senha do cabeçalho (PBKDF2-HMAC-SHA256).

## Modos

- **Charset:** escolha o conjunto de caracteres e o tamanho da senha (1–8). O log mostra as tentativas
  por segundo em tempo real.
- **Wordlist:** testa uma lista de senhas — a embutida (senhas comuns) ou uma sua, gerada no
  [Wordlist Generator](wordlist.md).

## Dicas

- Para alvos mais longos, prefira o modo **wordlist**: força bruta por charset cresce rápido demais.
- Gere listas sob medida (nome, datas, apelidos do alvo) no Wordlist Generator.
