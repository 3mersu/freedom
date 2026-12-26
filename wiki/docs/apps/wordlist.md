# Wordlist Generator

**Pacote:** `com.arend.freedom.tools.wordlist` · **Categoria:** Ataques de senha

Gera listas de senhas/palavras e salva em `Freedom/wordlists/<nome>.txt`, prontas para o
[Bruteforce](bruteforce.md). Mostra o caminho completo do arquivo salvo.

## Três modos

- **Charset combinatório:** escolha minúsculas, maiúsculas, dígitos e símbolos, com tamanho mínimo e
  máximo; gera todas as combinações. A estimativa de linhas aparece **antes** de gerar (ou "grande
  demais"), e **Parar** interrompe na hora, mantendo o que já foi escrito.
- **Palavras-alvo (perfil):** a partir de palavras-chave (nome, apelido, datas, time, pet…), aplica
  regras de *mangling* estilo **CUPP/John**: capitalização, maiúsculas, leetspeak
  (`a→@, e→3, o→0, i→1, s→$`), anexar anos/números/símbolos e concatenar pares de palavras.
- **Transformar wordlist:** carrega um `.txt` e aplica as mesmas regras, expandindo a lista.

## Detalhes

- A geração roda em segundo plano, com **progresso em tempo real** e prévia das primeiras linhas.
- A saída é **deduplicada** e gravada direto no arquivo.

## Fluxo típico

1. Gere uma lista aqui (ex.: perfil do alvo).
2. Abra o [Bruteforce](bruteforce.md), escolha o modo wordlist e aponte o arquivo salvo.
