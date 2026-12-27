# DNS/WHOIS Lookup

**Pacote:** `com.arend.freedom.tools.dnswhois` · **Categoria:** Coleta de informações

Mostra os **registros DNS** de um domínio e os **dados de registro** dele (WHOIS): quem registrou,
quando foi criado, quando expira e quais nameservers usa. Precisa de internet.

<figure markdown>
  ![DNS/WHOIS Lookup](../assets/dnswhois.png){ width="600" }
</figure>

## Como usar

1. Escolha **DNS** ou **WHOIS**.
2. Digite o domínio. Também dá para colar um link ou um e-mail: o app tira o domínio de lá.
3. Toque em **Consultar**.

Toque numa caixa de resultado para copiar o conteúdo dela.

## DNS

**Todos** consulta os sete tipos de uma vez, ou escolha só um:

| Tipo | O que mostra |
|---|---|
| **A** / **AAAA** | endereços IPv4 e IPv6 |
| **CNAME** | o nome para o qual este é um apelido |
| **MX** | servidores de e-mail, por prioridade (o menor número vem primeiro) |
| **NS** | servidores DNS do domínio |
| **TXT** | textos livres, como SPF, DKIM e verificações de propriedade |
| **SOA** | dados da zona: servidor principal, contato, serial e tempos |

O **TTL** é por quantos segundos a resposta pode ficar guardada em cache. Nomes com `_` também
funcionam, como `_dmarc.exemplo.com.br` em **TXT**.

As consultas vão por **HTTPS** para a Cloudflare (1.1.1.1) ou, se ela não responder, para o Google
(8.8.8.8), e não para o DNS da sua rede.

## WHOIS

- Usa o **RDAP**, o sucessor oficial do WHOIS, direto no servidor do registro de cada terminação (a
  lista vem da IANA). Onde não há RDAP, ou se ele falhar, usa o WHOIS clássico (porta 43) e mostra
  também a **resposta completa**.
- Em um subdomínio, como `www.exemplo.com.br`, procura o domínio registrado (`exemplo.com.br`).

!!! note
    Muitos registros escondem o nome do registrante por privacidade. Nesse caso aparece
    **não é público**. Algumas terminações de países não têm consulta pública nenhuma.

!!! note
    Os registros limitam consultas seguidas. Se o WHOIS falhar com a internet funcionando, espere um
    pouco e tente de novo.

!!! note
    O WHOIS clássico não é criptografado: quem controla a rede pode ver o domínio consultado.
