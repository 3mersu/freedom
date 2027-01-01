# APK Analyzer

**Pacote:** `com.arend.freedom.tools.apkanalyzer` · **Categoria:** Utilitários

Abre um **APK** — de um arquivo ou de um app instalado — e mostra o que ele é por dentro, **sem root
e sem instalar nada**. A análise nativa roda em Kotlin, offline; a decompilação mais profunda é
opcional, pelo [Termux](terminal.md).

## Como usar

1. Toque em **Escolher arquivo APK** e selecione um `.apk`, ou em **App instalado** para analisar um
   app que já está no aparelho.
2. O relatório aparece na hora, dividido em seções. Toque em qualquer bloco para **copiar** o texto.

### O que a análise nativa mostra

- **Visão geral:** pacote, versão (nome e código), API mínima e alvo, tamanho e o **SHA-256** do APK.
- **Assinatura:** esquemas encontrados (**v1/v2/v3**) e o **certificado** do assinante, com a
  impressão digital **SHA-256** — útil para conferir se dois APKs foram assinados pela mesma chave.
- **Indicadores de segurança:** se o app é **depurável** (`android:debuggable`), se **permite backup**
  e se **HTTP sem criptografia** é liberado por padrão (depende da API alvo).
- **Permissões:** todas as solicitadas, com as **sensíveis em destaque** (localização, câmera,
  microfone, contatos, SMS/chamadas, armazenamento e as permissões de alcance amplo).
- **Componentes exportados:** activities, services, receivers e providers acessíveis por outros apps
  — a primeira coisa a olhar numa superfície de ataque.
- **Bibliotecas nativas:** os `.so` incluídos, agrupados por arquitetura (ABI).
- **Conteúdo, URLs, IPs e possíveis segredos:** o app varre os bytes do APK (dex, recursos, assets)
  atrás de **URLs**, **endereços IP** e padrões que parecem **chaves/segredos** (Google, AWS, GitHub,
  Stripe, JWT, chaves privadas…).

!!! warning "As detecções são pistas, não provas"
    A busca por segredos é heurística: ela acha o que *parece* uma chave. Confirme sempre antes de
    concluir qualquer coisa. E analise apenas apps seus ou que você tenha permissão para inspecionar.

## Backend Termux (jadx / apktool)

A análise nativa lê o manifesto e os metadados, mas **não reconstrói o código**. Marcando
**Utilizar Termux**, o APK Analyzer ganha **decompilação de verdade** — o app entrega o APK ao
[Termux](terminal.md), o Termux roda a ferramenta e o app traz a saída de volta.

**Por que o Termux faz diferença aqui** (o que o celular não faz sozinho):

- **jadx** transforma o *bytecode* Dalvik de volta em **Java legível**. Ler a lógica do app — e não
  só as permissões — depende de decompilar, e isso não existe em Kotlin puro no aparelho.
- **apktool** decodifica o **AndroidManifest.xml de verdade** e todos os recursos, e desmonta o
  código em **smali**, expondo atributos que o parser do próprio Android esconde.
- **Diff entre versões:** escolhendo um **segundo APK**, o app decodifica os dois com o apktool e
  roda um `diff` — mostrando exatamente o que mudou no smali e nos recursos entre duas versões.

### Como ligar

1. Analise um APK primeiro. Depois marque **Utilizar Termux**. Se o Termux já estiver instalado, a
   opção já vem marcada.
2. **Sem o Termux?** O Freedom avisa e abre a página de instalação (F-Droid). Instale, abra o Termux
   uma vez e volte.
3. Escolha o **decompilador** (jadx ou apktool). Na primeira vez, **com o seu consentimento**, o
   Freedom roda `pkg install jadx` (ou `apktool`) — nada é instalado sem você confirmar.
4. Toque em **Decompilar**. A tarefa roda em **segundo plano** com uma notificação (foreground
   service), então dá para sair do app sem perder o resultado, e o **Parar** encerra na hora.

!!! note "Onde sai o resultado"
    Para o Termux conseguir ler o APK, o Freedom o copia para a pasta `Freedom/home/apkanalyzer/`
    (peça **acesso ao armazenamento** se for solicitado). A saída completa do jadx/apktool fica salva
    lá também, para você navegar pelo [Files](files.md) ou pelo próprio Termux. No app aparece um
    resumo (contagem de arquivos e o manifesto decodificado).

!!! note "Conectar o Termux uma vez"
    Para o Freedom falar com o Termux, ele precisa de `allow-external-apps=true`. No Termux rode:
    `echo allow-external-apps=true >> ~/.termux/termux.properties && termux-reload-settings`.
    Instale o Termux pelo **F-Droid** ou **GitHub** — a versão da Play Store é antiga e não suporta
    esse recurso.
