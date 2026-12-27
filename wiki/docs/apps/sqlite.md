# SQLite Viewer

**Pacote:** `com.arend.freedom.tools.sqlite` · **Categoria:** Utilitários

Abre bancos de dados SQLite e mostra as tabelas, a estrutura e os dados. Também roda consultas SQL. Serve para examinar
bancos de apps, backups e arquivos de uma análise forense. **Offline**, sem permissão de internet.

<figure markdown>
  ![SQLite Viewer](../assets/sqlite.png){ width="700" }
</figure>

## Abrir um banco

1. Toque em **Abrir banco…** e escolha o arquivo. O nome não importa: o app reconhece o SQLite pelo conteúdo.
2. Se houver um arquivo com o mesmo nome terminado em **`-wal`**, selecione os dois juntos.

Também dá para usar **Abrir com** ou **Compartilhar** em um gerenciador de arquivos.

O app trabalha em uma **cópia privada**, então precisa de espaço livre igual ao tamanho do arquivo. A cópia é apagada
quando você sai. Se o Android encerrar o app antes disso, ela é apagada na próxima vez que ele abrir.

### O que é o arquivo -wal

Muitos apps gravam as mudanças primeiro no `-wal` e só depois no banco. Sem ele, as **mensagens ou registros mais
recentes podem não aparecer**. O app avisa quando o banco trabalha assim e o `-wal` não foi aberto junto.

## Tabelas

Toque em uma tabela ou view:

- **Dados:** 50 linhas por vez. `<` e `>` mudam de página, `«` e `»` vão para o começo e o fim. O total aparece depois,
  porque contar uma tabela grande demora.
- **Estrutura:** colunas, tipos, chave primária, chaves estrangeiras, índices, triggers e o comando que criou a tabela.
- **SQL:** abre a consulta com essa tabela já escrita.

Toque em uma **linha** para ver os valores completos. Um **BLOB** (dados binários) aparece em hexadecimal e em texto.
Toque em uma caixa para copiar o valor.

## Consulta SQL

Escreva o comando e toque em **Executar**. O resultado também vem em páginas, e **Parar** interrompe uma consulta
demorada.

```sql
SELECT nome, count(*) AS total
FROM clientes
GROUP BY nome
ORDER BY total DESC
```

- Separe vários comandos com `;`. Aparece o resultado do último que devolve linhas.
- Comandos executados juntos **funcionam todos ou não mudam nada**. Por isso `BEGIN`, `COMMIT` e `ROLLBACK` não são
  aceitos.
- `PRAGMA` e `EXPLAIN` funcionam, limitados às primeiras 50 linhas.
- Se der erro, o app mostra o motivo que o próprio SQLite informou, em inglês.

O SQLite usado é o do Android, então recursos novos da linguagem dependem da versão do seu celular. Veja a sua com
`SELECT sqlite_version()`.

## Mudar os dados

O banco abre **somente para leitura**. Para usar `INSERT`, `UPDATE`, `DELETE`, `DROP` e outros:

1. Na tela do arquivo, ligue **Permitir escrita** e confirme.
2. Execute os comandos. Os que apagam ou substituem dados pedem confirmação, com um aviso mais forte quando afetam a
   **tabela inteira**, como um `DELETE` sem `WHERE`.
3. Volte e escolha **Salvar como…**, para criar um arquivo novo, ou **Salvar no original**.

Até salvar, só a cópia muda. Para desfazer tudo, abra o arquivo de novo sem salvar.

!!! warning
    **Salvar no original** substitui o arquivo e não pode ser desfeito. Se o Android encerrar o app antes de você
    salvar, as mudanças se perdem.

Um banco que usa `-wal` só pode ser salvo em um **arquivo novo**: o `-wal` antigo, ao lado do banco modificado, poderia
corrompê-lo.

!!! note
    Em uma análise forense, guarde o arquivo original e o hash dele, que você pode calcular no
    [Hash Toolkit](hash.md). Registros apagados não aparecem aqui: recuperá-los exige outras ferramentas.

## Problemas comuns

- **"Não é um banco SQLite ou está criptografado":** bancos com senha (SQLCipher) e os backups `.crypt15` do WhatsApp
  precisam ser descriptografados antes.
- **Não encontro o banco de um app instalado:** ele fica na pasta privada do app, que o Android não abre sem root. Use
  um backup ou a exportação do próprio app.
- **"no such module" ou "no such collation sequence":** o banco usa uma extensão que o Android não tem. As outras
  tabelas continuam funcionando. Se aconteceu com a escrita permitida, tente de novo em somente leitura.
- **"database disk image is malformed":** o arquivo está corrompido ou foi copiado pela metade.
