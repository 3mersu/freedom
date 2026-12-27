# Hash Toolkit

**Pacote:** `com.arend.freedom.tools.hash` · **Categoria:** Utilitários

Gera hashes de textos, identifica o tipo de um hash e confere a integridade de arquivos. **Offline**,
sem permissão de internet.

<figure markdown>
  ![Hash Toolkit](../assets/hash.png){ width="700" }
</figure>

Toque numa caixa de resultado para copiar o conteúdo dela.

## Gerar

Digite ou cole um texto e o app mostra na hora o **MD5**, o **SHA-1**, o **SHA-256** e o **SHA-512**. O
texto é lido em UTF-8, e espaços e quebras de linha contam.

### bcrypt

O **bcrypt** é feito para guardar senhas: é lento de propósito. O **custo** vai de 4 a 16, e cada passo
dobra o tempo. O app gera hashes `$2b$`.

- O **salt** é aleatório, então cada bcrypt do mesmo texto sai diferente.
- O bcrypt só usa os primeiros **72 bytes** do texto. O app avisa quando o resto é ignorado.

### Comparar

Cole um hash em **Comparar com** para saber se ele é do texto digitado. Funciona com MD5, SHA-1, SHA-256,
SHA-512 e bcrypt (`$2a$`, `$2b$` e `$2y$`, com custo de 4 a 16).

## Identificar

Cole um hash para saber de que tipo ele é:

- **Reconhecido pelo formato:** o hash traz a própria marca, como bcrypt (`$2b$`), Argon2 (`$argon2id$`),
  sha512crypt (`$6$`), yescrypt (`$y$`), phpass, Django, LDAP, MySQL, PostgreSQL, SQL Server e Kerberos.
  No bcrypt aparecem também o custo e o salt.
- **Mais provável** e **Também possível:** quando só há o tamanho para olhar. 32 dígitos, por exemplo,
  podem ser MD5, NTLM ou MD4.

!!! note
    Pelo tamanho, a resposta é um **palpite**: algoritmos diferentes geram hashes do mesmo tamanho, e o
    hash em si não diz qual foi usado.

## Verificar arquivo

1. Cole em **Hash esperado** o valor divulgado pelo autor do arquivo.
2. Toque em **Escolher arquivo…**.
3. O app calcula os quatro hashes e mostra **✓ Confere** ou **✗ Não confere**.

O hash esperado pode ser MD5, SHA-1, SHA-256 ou SHA-512, e o app descobre qual é. Também dá para colar uma
linha como `hash  arquivo.iso` ou a lista inteira de um `SHA256SUMS`: basta uma das linhas ser a do arquivo.
Se o texto colado tiver mais de um algoritmo, todos precisam conferir.

!!! warning
    MD5 e SHA-1 servem para achar downloads corrompidos, mas já é possível criar arquivos diferentes com o
    mesmo hash. Contra adulteração, prefira SHA-256 ou SHA-512.
