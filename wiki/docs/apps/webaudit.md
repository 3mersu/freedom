# Web Audit (Auditor web)

**Pacote:** `com.arend.freedom.tools.webaudit` · **Categoria:** Web

Faz uma verificação **passiva** de segurança de um site e dá uma nota com sugestões.

## O que verifica

- **HTTPS** e o **certificado** (validade, cadeia).
- **Cabeçalhos de segurança** (HSTS, CSP, X-Frame-Options etc.).
- **Cookies** e seus atributos de segurança.

No fim, mostra uma **nota** e as **correções** recomendadas.

!!! note "Passivo"
    É uma análise passiva: o app apenas carrega o site e lê o que ele responde. Não faz ataques nem
    testa vulnerabilidades ativas.
