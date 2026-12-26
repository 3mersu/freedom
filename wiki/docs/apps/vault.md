# Vault (Cofre)

**Pacote:** `com.arend.freedom.tools.vault` · **Categoria:** Ataques de senha

Um cofre de senhas **offline**.

## Recursos

- **Criptografia AES-256-GCM**, com uma **senha mestra** que abre o cofre.
- **Gerador de senhas** fortes.
- **Backup criptografado**, para levar o cofre para outro aparelho.

## Como usar

1. Na primeira vez, defina a senha mestra.
2. Adicione suas entradas (serviço, usuário, senha, notas).
3. Para backup, exporte o arquivo criptografado e guarde em lugar seguro.

!!! danger "Não há recuperação da senha mestra"
    O cofre é criptografado com a sua senha mestra. Se você esquecê-la, não há como recuperar o
    conteúdo — nem o app nem ninguém consegue abrir sem ela.
