# Changelog

## 0.4.0 (em desenvolvimento)

### Novo app: APK Analyzer
- Abre um **APK** (de um arquivo ou de um **app instalado**) e mostra o que ele é por dentro, **sem root
  e sem instalar nada**. Análise **nativa em Kotlin, offline**: pacote, versão, API mín/alvo, tamanho e
  **SHA-256**; **assinatura** (esquemas v1/v2/v3 e certificado com impressão SHA-256); indicadores de
  segurança (**depurável**, **allowBackup**, HTTP sem criptografia); **permissões** com as **sensíveis em
  destaque**; **componentes exportados**; **bibliotecas nativas** por ABI; e uma varredura dos bytes (dex,
  recursos, assets) atrás de **URLs, IPs e possíveis segredos** (Google, AWS, GitHub, Stripe, JWT, chaves…).
- **Backend Termux (opcional)** reaproveitando a ponte do core: marcando **Utilizar Termux**, ganha
  **decompilação de verdade** — **jadx** reconstrói o **Java** e **apktool** decodifica o manifesto, os
  recursos e o **smali** reais. Dá ainda para **comparar duas versões** (diff do apktool entre dois APKs).
  **Se o Termux já estiver instalado, a opção já vem marcada**; a instalação de `jadx`/`apktool` só acontece
  **com o seu consentimento**. A decompilação roda num **serviço em primeiro plano** (continua ao trocar de
  app) e a saída completa fica salva na pasta `Freedom/home/apkanalyzer/`. Entra no menu em **Utilitários** e
  na Freedom Store.

### Port Scanner com backend Termux (nmap)
- Nova opção **Utilizar Termux** no Port Scanner. Marcada, a varredura passa a rodar o **nmap** de verdade
  pelo [Termux](https://3mersu.github.io/freedom/apps/terminal/) em vez do scanner de sockets em Kotlin: ganha
  **detecção de serviço/versão** (`-sV`), **scripts NSE** e uma **varredura UDP** de verdade.
- **Se o Termux já estiver instalado, a opção já vem marcada.** Se não estiver, o app avisa e abre a página de
  instalação (F-Droid). Na primeira vez, **com o seu consentimento**, o Freedom roda `pkg install nmap` para
  instalar a ferramenta — nada é instalado sem você confirmar.
- A varredura nmap roda num **serviço em primeiro plano** com notificação, então **continua quando você troca de
  app** e dá para parar pela notificação. O scanner de sockets nativo continua igual para quem não usa Termux.
- **Ponte reutilizável app↔Termux** no core (`com.arend.freedom.core.termux.Termux` + a opção de UI compartilhada),
  para as próximas ferramentas reaproveitarem o mesmo padrão: o app manda o comando, o Termux executa e o app
  formata a saída, usando o serviço `RUN_COMMAND` do Termux.

### Novo app: Netcat
- Um **netcat** no celular, sem root. Dois modos: **Escutar** uma porta TCP (como `nc -lvp PORTA`) para
  receber um **reverse shell**, e **Cliente** para conectar em um `host:porta` por **TCP ou UDP** e trocar dados.
- O **log da conexão** mostra de onde veio (host e porta), o que chega e o que você envia, com um campo para
  **mandar comandos de volta** e escolher a quebra de linha (**LF**, **CRLF** ou nenhuma).
- **Resolve a falta de memória:** a escuta roda num **serviço em primeiro plano** com notificação fixa, então
  a conexão **continua de pé quando você troca de app** — dá para deixar escutando e ir ao navegador disparar o
  shell sem o Android matar a conexão. Dá para parar pela notificação ou pelo app.
- Portas abaixo de 1024 exigem root, então o app usa **portas altas** (3333 por padrão) e avisa com clareza
  quando algo falha (porta em uso, conexão recusada, host não encontrado…). Entra no menu na categoria **Rede**
  e na Freedom Store.

### Novo app: Dir Buster
- Procura **páginas, arquivos e pastas escondidos** em um site testando uma **wordlist** de caminhos comuns
  (`login.php`, `robots.txt`, `admin`, `backup.zip`…). Vem com uma lista interna pronta, e dá para **carregar a sua** de
  um `.txt` ou digitar caminhos extras.
- Testa também as **extensões** que você escolher (`php`, `html`, `txt`…) em cada caminho, com **requisições em
  paralelo** e tempo limite ajustáveis. Mostra o que achou **ao vivo**, com o código HTTP de cada um (200, 301, 403…) e
  para onde um redirecionamento aponta.
- Não segue redirecionamentos sozinho, então um `301`/`403` aparece como achado — útil em CTFs como o **Pickle Rick**
  para encontrar a página de login. Entra no menu na categoria **Web** e na Freedom Store.

### Novo app: VPN Client
- Conecta em servidores **OpenVPN** com um arquivo **`.ovpn`**, como o do **TryHackMe**: importe, toque em
  **Conectar** e pronto. Dá para guardar vários perfis.
- Mostra o **seu IP na VPN** (toque para copiar), o servidor, o tempo, o tráfego e as redes que passam por ela. O resto
  da internet continua fora da VPN, a não ser que o servidor peça tudo.
- Continua ligado com o app fechado, com um botão para desconectar na notificação, e **reconecta sozinho** quando a rede
  muda. Se algo falha, explica o motivo e o que fazer.
- O protocolo foi escrito em Kotlin, dentro do próprio Freedom. Os perfis ficam só no app, porque têm a sua chave
  particular. Entra no menu na categoria **Rede** e na Freedom Store.

### Área de trabalho com 3 páginas
- **Arraste para os lados** para mudar de página. Os pontos embaixo mostram em qual você está, e o botão Início volta
  para a primeira.
- Cada página tem seus **ícones, pastas, arquivos e widgets**. O que você já tinha continua na primeira.
- Para levar um ícone ou pasta a outra página, segure e arraste até a **borda da tela**. Widgets mudam de página pelo
  menu (toque e segure).

### Novo app: SQLite Viewer
- Abre bancos SQLite do celular (`.db`, `.sqlite`, `.sqlite3`) e mostra as **tabelas**, a **estrutura** e os **dados**,
  50 linhas por vez. Lê também o arquivo `-wal`, que guarda as mudanças mais recentes.
- Roda **consultas SQL**, com botão para parar as demoradas e o motivo do erro quando algo falha.
- Abre **somente para leitura**. Com **Permitir escrita**, as mudanças vão para uma cópia, e o arquivo original só muda
  se você salvar por cima. Comandos que apagam ou substituem dados pedem confirmação.
- **Offline**, sem permissão de internet. Entra no menu na categoria **Utilitários** e na Freedom Store.

### Novo app: Wi-Fi Scanner
- Lista as redes Wi-Fi por perto, do sinal mais forte para o mais fraco: nome, BSSID, **fabricante**, canal, banda,
  **segurança**, sinal e distância aproximada. Filtra por banda e por segurança.
- Destaca as redes **abertas** e as de **segurança fraca** (WEP, WPA, TKIP) e explica o risco e o que fazer.
- O sinal da rede conectada atualiza a cada segundo; o das outras, a cada 31 segundos, por um limite do Android que a
  wiki ensina a desligar.
- **Só observa:** não conecta nem testa senhas. Sem permissão de internet. Entra no menu na categoria **Redes Sem
  Fio** e na Freedom Store.

### Network Info: quem está na sua rede
- Cada aparelho encontrado mostra **nome, fabricante, IP, MAC** e tempo de resposta. O nome vem do roteador ou do
  próprio aparelho, e a busca agora acha também quem **ignora ping**, e
  insiste com quem demora a responder, como um celular economizando bateria.
- Avisa quando o aparelho usa **MAC aleatório**, que pode mudar e não serve como identidade fixa.
- **Apelidos:** toque num aparelho para dar um nome a ele. Fica salvo no celular e aparece nas próximas buscas.
- **Busca e filtros:** ache um aparelho por nome, apelido, fabricante, IP ou MAC, ou mostre só um tipo (celular, TV,
  câmera, computador…). O tipo é deduzido pelo nome e pelo fabricante, e o apelido corrige.
- Botão **Ajuda** e botão para copiar a lista.
- No Android 14 ou mais novo, o Play Protect pode avisar que o app foi feito para uma versão mais antiga: é o que
  permite ver os MACs. A wiki explica.

### Novo app: Bluetooth Scanner
- Procura ao mesmo tempo os aparelhos **BLE** e **Bluetooth clássico** por perto, do sinal mais forte para o
  mais fraco, com o **sinal ao vivo**.
- De cada um: nome, MAC, tipo, fabricante pelo MAC, classe, serviços e o **anúncio BLE** completo, já
  interpretado e em bytes. Avisa quando o endereço é **aleatório**.
- **Só escuta:** não conecta nem pareia. Sem permissão de internet. Entra no menu na categoria **Redes Sem
  Fio** e na Freedom Store.

### Novo app: NFC Tools
- **Ler:** modelo, UID, tecnologias, espaço, se a tag é gravável e bloqueável, e cada registro NDEF (texto,
  link, contato, Wi-Fi, app…), já interpretado e em bytes. Opcionalmente, a **memória bruta** de NTAG,
  MIFARE Ultralight e MIFARE Classic.
- **Gravar:** texto, link, contato ou Wi-Fi, com conferência depois de gravar, e **Apagar**.
- **Bloquear:** deixa a tag somente leitura para sempre, com aviso e confirmação.
- **Offline**, sem permissão de internet. Entra no menu na categoria **Redes Sem Fio** e na Freedom Store.

### Hash Toolkit (antes Hash)
- **Gerar:** além de **MD5, SHA-1, SHA-256 e SHA-512**, agora também **bcrypt**, com custo de 4 a 16. O
  resultado aparece na hora e inteiro, e dá para comparar o texto com um hash, inclusive bcrypt.
- **Identificar:** cole um hash e o app diz o tipo pelo formato (bcrypt, Argon2, sha512crypt, MySQL…) ou dá
  um palpite pelo tamanho, com as outras possibilidades.
- **Verificar arquivo:** compara com o valor esperado e mostra ✓ ou ✗. Aceita também uma linha ou uma lista
  inteira de `SHA256SUMS`. Arquivos grandes mostram o progresso.
- Botão **Ajuda**, que abre a página do app na wiki. **Offline**, sem permissão de internet.

### Novo app: DNS/WHOIS Lookup
- **DNS:** registros **A, AAAA, CNAME, MX, NS, TXT e SOA** de um domínio, todos de uma vez ou um só, por
  HTTPS (Cloudflare, com o Google de reserva).
- **WHOIS:** registrante, registrar, datas de criação e expiração, nameservers e status. Usa o RDAP, o
  sucessor oficial do WHOIS, e o WHOIS clássico onde ele não existe.
- Botão **Ajuda** no topo, que abre a página do app na wiki. Os outros apps podem usar o mesmo botão.
- Entra no menu na categoria **Coleta de Informações** e na Freedom Store.

### Wiki
- Nova **wiki** em site próprio (GitHub Pages, a partir da pasta `wiki/`): uma página de ajuda para cada
  app, além de instalação, personalização, como criar um app, como compilar e FAQ. Publicada
  automaticamente a cada push na `main`.
- O **README** foi enxugado: agora traz só a descrição, o link da wiki e o link do Instalador.
- Novo web app padrão **Freedom Wiki**, que já vem na lista oficial ao instalar o sistema.

### Download mais fácil
- Botão **Baixar o Instalador** no topo da página do projeto: baixa direto o único arquivo necessário.
- A página de downloads agora começa com o link do Instalador e explica que os outros APKs são opcionais.

### Novo app: Encoder/Decoder
- Codifica e decodifica **Base64** (normal e seguro para URL), **Hex**, **URL** e **ROT13** (ou qualquer
  deslocamento de 1 a 25), com o resultado na hora. **Offline**, sem permissão de internet.
- **JWT:** mostra cabeçalho, conteúdo, datas e assinatura do token. Não verifica a assinatura.
- **Usar como entrada** desfaz várias camadas em sequência. O que não é texto aparece em hex.
- Também aparece no **Compartilhar** de texto de outros apps.
- Entra no menu na categoria **Utilitários** e na Freedom Store.

### Novo app: Esteganografia
- **Esconde** um arquivo ou uma mensagem dentro de uma imagem (JPEG, PNG, WebP, HEIC…, salva como PNG) ou de um
  áudio WAV, e **extrai** de volta com a senha. **Offline**, sem permissão de internet.
- O segredo é comprimido, criptografado (AES-256-GCM, chave por PBKDF2) e espalhado pelos bits menos
  importantes dos pixels ou amostras. O app mostra quanto cabe em cada arquivo.
- Também aparece no **Compartilhar** da galeria, pronto para extrair.
- Formato próprio: não abre arquivos do steghide, nem o steghide abre os dele.
- Entra no menu na categoria **Coleta de Informações** e na Freedom Store.

### Metadata Viewer (antes EXIF Metadata Viewer)
- Agora examina **qualquer arquivo**, não só imagens, pelo botão ou pelo **Compartilhar** de outros apps.
- Para todos: **tipo real** pelo conteúdo, com aviso quando a extensão não combina, data, **MD5**, **SHA-1** e SHA-256.
- **PDF:** autor, programa, datas, páginas, criptografia, JavaScript, arquivos embutidos e versões salvas.
- **Word, Excel, PowerPoint, LibreOffice e EPUB:** autor, quem salvou por último, empresa, revisões e datas.
- **Áudio e vídeo:** título, artista, duração, data e localização. **ZIP e APK:** lista de arquivos com datas.
- Corrigido: o app publicado não mostrava EXIF nem **localização** de **nenhuma foto**, porque a otimização do APK
  removia uma parte da biblioteca. Fotos **HEIC** com o índice no fim, como as da Samsung, também são lidas.
- **Busca geral:** procura EXIF e XMP dentro de qualquer arquivo, como as fotos dentro de um PDF, mesmo sem um leitor
  próprio para o formato. Se um leitor falha, o relatório diz qual foi o erro.
- Novos formatos: **Office 97-2003**, RTF, HTML, SVG, texto, **MKV/WebM**, GZIP, programas do Windows e **APK**
  (pacote, versão e permissões).
- GIFs animados mostram um resumo dos quadros em vez de repetir os dados de cada um.
- Avisa quando o Android pode ter entregue uma cópia sem GPS, o que também muda os hashes.

### Novo app: EXIF Metadata Viewer
- Lê os metadados de uma ou mais fotos (JPEG, HEIC, PNG, WebP, TIFF e RAW), **offline**: o app nem tem
  permissão de internet. Também aparece no **Compartilhar** da galeria.
- **Localização:** coordenadas, altitude e direção, com botão para abrir no mapa.
- **Resumo:** data com fuso, hora do GPS, câmera, lente, número de série, programa, autor e comentários.
- **Todos os dados** EXIF, notas do fabricante, IPTC, XMP e ICC, mais o SHA-256, com **Copiar relatório**.
- Entra no menu na categoria **Coleta de Informações** e na Freedom Store.

### Novo app: Network Info
- Mostra **IP local**, IPv6, **gateway**, **DNS**, DNS privado, domínio e MTU de cada rede conectada
  (Wi-Fi, dados móveis, Ethernet e VPN) e se atualiza sozinho quando a rede muda.
- **IP público** (IPv4 e IPv6) por HTTPS, consultado só quando você toca no botão.
- **Aparelhos na rede:** procura quem responde na faixa local (ping e conexões TCP, sem root), com
  progresso em tempo real, o nome quando a rede informa um, e botão **Parar** imediato.
- Entra no menu na categoria **Coleta de Informações** e na Freedom Store.

### Novo app: Wordlist Generator
- Gera listas de senhas/palavras e salva em `Freedom/wordlists/<nome>.txt`, prontas para o seletor
  de wordlist do **Bruteforce**. Mostra o caminho completo do arquivo salvo.
- **Três modos:**
  - **Charset combinatório:** escolha minúsculas, maiúsculas, dígitos e símbolos, com tamanho
    mínimo e máximo; gera todas as combinações. A estimativa de linhas é mostrada **antes** de gerar
    (ou "grande demais") e **Parar** interrompe na hora, mantendo o que já foi escrito.
  - **Palavras-alvo (perfil):** a partir de palavras-chave (nome, apelido, datas, time, pet…), aplica
    regras comuns de *mangling* estilo CUPP/John: capitalização, `MAIÚSCULAS`, leetspeak
    (`a→@, e→3, o→0, i→1, s→$`), anexar anos/números/símbolos e concatenar pares de palavras.
  - **Transformar wordlist:** carrega um `.txt` (via `ActivityResultContracts.OpenDocument`) e aplica
    as mesmas regras, expandindo a lista.
- UI escura com prévia das primeiras linhas, contador de linhas estimado e progresso **em tempo real**
  via *coroutine* em `Dispatchers.IO` com `StateFlow` — a geração nunca roda na *UI thread* (sem o
  antigo bug de progresso travado em 0). Saída deduplicada e transmitida direto para o arquivo.
- Entra no menu na categoria **Ataques de Senha**, junto do Bruteforce.

### Novo app: Port Scanner
- Encontra portas **TCP e UDP** abertas em um host ou IP, com sockets diretos em Kotlin: sem root,
  sem `Runtime.exec` e sem binários externos.
- Portas comuns, 1-1000, todas ou uma lista própria (`22,80,8000-8100`), com ajuste de conexões
  simultâneas e de tempo limite.
- Progresso e log em tempo real, com o serviço comum de cada porta aberta. **Parar** interrompe na
  hora, e girar a tela não cancela o scan.
- Entra no menu na categoria **Coleta de Informações**.

### Novo app: Bruteforce (Zip/Rar)
- Recuperação de senha **offline** para seus próprios arquivos **ZIP** (ZipCrypto) e **RAR5**.
- Leitura binária direta, sem `Runtime.exec` e sem bibliotecas externas: o ZIP é validado pelo
  *check byte* do cabeçalho local (CRC-32) e confirmado por CRC; o RAR5 é verificado pelo valor
  de conferência de senha do cabeçalho (PBKDF2-HMAC-SHA256).
- UI escura com seletor de arquivo, charset, tamanho da senha (1–8) e log em tempo real com
  tentativas por segundo. Entra no menu na categoria **Ataques de Senha**.
- Modo **wordlist** com lista de senhas comuns embutida no app, além do ataque por charset.
- Correção: o log de progresso agora atualiza em tempo real durante o ataque (antes ficava
  parado em 0 até o fim).

### Web apps: tela cheia e correções
- Os web apps abrem **em tela cheia**, sem a barra do topo. O botão voltar navega pela página e,
  na primeira página, sai do web app.
- Corrigido: abrir um web app pela gaveta com outro minimizado trazia o minimizado de volta. Agora
  cada web app abre no seu próprio "task".
- Corrigido: a tela de Papel de parede dizia "nenhum wallpaper" quando era só falta de permissão —
  agora ela pede o acesso aos arquivos.
- Lista oficial de web apps atualizada (47, com as tags do projeto); links de rastreamento limpos de
  novo e o endereço do Wappalyzer corrigido.

### Sistema de arquivos padrão
- O Freedom agora vem com um sistema de arquivos padrão: **39 web apps** (OSINT, CTF, pentest…),
  com tags, e **11 wallpapers**. Entra nos dois modos de instalação (personalizado e completo).
- O instalador **baixa o bundle do idioma escolhido** (inglês ou português) e extrai na pasta
  Freedom ao final da instalação, sem nunca sobrescrever o que o usuário já tem.
- Nomes dos apps ficam em inglês nas duas versões; só as tags mudam de idioma.
- Removida a separação "wallpapers do sistema / do usuário": as Configurações listam simplesmente
  o que está na pasta `Freedom/wallpapers`.
- A área de trabalho passou de `Freedom/Desktop` para `Freedom/home/Desktop` (os arquivos antigos
  são movidos sozinhos).
- Tirado o lixo de rastreamento de URLs de dois web apps, e a Wikipedia saiu dos padrões.

### Web apps: abrir, tags e busca
- Corrigido: os web apps não abriam. O navegador WebApp ficou invisível ao launcher por causa da
  visibilidade de pacotes do Android 11+; o launcher agora o declara e consegue abrir cada web app.
- Cada web app aceita **tags** no `package.info` (linha `tags=capture the flag, hacker, training`).
- A busca da gaveta agora acha apps por **nome, tags e pacote** (não só pelo nome).
- No diálogo de adicionar/editar web app há um campo de **tags** (separadas por vírgula).

### Freedom Store (antes: Atualizador)
- O nome é **Freedom Store** em qualquer idioma. Os outros apps passam a ter nome só em inglês na
  próxima atualização de cada um.
- O Atualizador virou uma loja: apps separados por categoria, busca (ignora acentos), filtro por
  categoria e uma página para cada app com descrição, versão, tamanho e origem.
- Nova aba **Meus apps**: atualizar (um ou todos), abrir e desinstalar. Launcher, Configurações e a
  própria loja são do sistema e não têm o botão de desinstalar.
- Dá pra tocar em vários apps: eles entram numa fila, com o progresso do download.
- Os catálogos aceitam `icon` (PNG por https), mostrado antes de instalar.
- Antes de instalar, a loja confere se o APK baixado é mesmo do pacote anunciado no catálogo.
- "Verificar atualizações" nas Configurações abre a loja direto em **Meus apps**.
- O pacote continua `com.arend.freedom.updater`, então a loja chega como atualização normal.

### Barra de tarefas só com favoritos
- A barra mostra apenas os apps que você escolheu: segure um app e toque em **Adicionar à barra de tarefas**.
- Os apps abertos não aparecem mais por padrão; dá pra religar em Configurações.
- Segurar um favorito na própria barra abre a opção de remover.
- Segurar um web app na gaveta mostra as opções de favorito e, no mesmo menu, **Editar web app**.
- Cada web app pode ser favorito (ou atalho na área de trabalho) separadamente.

### Web apps na gaveta de apps
- Cada web app vira um item próprio na gaveta, numa nova categoria **Web apps** entre **Sistema**
  e **Outros**. Tocar abre o site direto no navegador do Freedom.
- Agora cada web app tem sua **própria pasta** em `Freedom/webapps/<nome>/` (estilo Kali), com
  `package.info` (nome e endereço) e `icon.png` opcional. Outros arquivos do app podem ficar na
  mesma pasta. O webapps.json antigo é migrado automaticamente (vira `webapps.json.bak`).
- O **ícone** é lido de `icon.png`; sem ele, mostra a inicial do nome.
- Em vez de um app separado pra criar web apps, há um **+** na frente de **Web apps** na gaveta
  (adicionar) e um **+** na frente de **Apps Android** (abrir o seletor). Toque longo num web app
  abre editar/remover/trocar ícone.
- O app WebApp virou só o navegador (aberto pela gaveta); deixou de aparecer como app de criação.

### Área de trabalho: arquivos, pastas e novos widgets
- Nova pasta **`Freedom/Desktop`**: tudo que está nela aparece na área de trabalho, e o que você cria,
  renomeia ou apaga lá muda na pasta de verdade. O Arquivos ganhou um atalho para ela.
- Segure um espaço vazio pra criar pasta ou arquivo; segure um item pra abrir, renomear ou apagar.
  Solte um arquivo sobre uma pasta pra movê-lo pra dentro.
- Pastas abrem no Arquivos, textos no Editor e o resto no app que você escolher.
- Widget **Calendário**: o mês atual com o dia de hoje marcado; as setas trocam de mês.
- Widget **Clima**: agora e próximos dias, pela localização aproximada. Os dados são do
  [Open-Meteo](https://open-meteo.com) (CC BY 4.0, sem conta). A permissão só é pedida quando você toca
  no widget, e a posição enviada é arredondada para cerca de 1 km.
- A área de trabalho rola quando widgets e ícones não cabem na tela (antes os ícones sumiam).
- Corrigido: segurar um ícone com o dedo parado podia abrir o app em vez do menu.

### Terminal: modo shell do Termux
- `termux start` (ou `tx start`) entra num modo shell: o prompt vira **freedom@termux** e tudo que
  você digita vai pro Termux. `exit` volta pra **freedom@android**.
- A pasta atual é rastreada entre comandos, então `cd` "cola" e a sensação é de um shell de verdade.
- Programas de tela cheia (nano, htop, vim…) avisam pra usar `tx -t`, que abre uma sessão real.
- Limite sem root: estado de shell além da pasta (ex.: `export`, funções) não persiste entre comandos,
  porque cada um roda num bash novo do Termux.

### Navegador Dev (novo app)
- Navegador de inspeção (uma "aba", foco em desenvolvedor), sobre o WebView do Android.
- **Console**: mostra os `console.log/warn/error` da página e tem um campo pra rodar JS (eval).
- **Fonte**: ver o HTML renderizado (DOM) ou o HTML bruto (rebaixado), e salvar em `Freedom/home`
  (abre no Editor).
- **Tráfego**: lista as requisições da página (método, tipo, URL); tocar copia a URL.
- **Segurar pra baixar**: imagens e links de mídia via long-press, salvos em Downloads.
- **Extras**: User-Agent desktop/mobile, limpar cache e cookies, recarregar/parar.
- Limites do WebView sem root: corpo das respostas e vídeos em `blob:` nem sempre dá pra capturar.

### Papéis de parede e sistema
- Novos papéis de parede padrão: 7 imagens (uma para cada cor de tema) — águia ciano, circuito azul,
  grade verde, código vermelho, ondas âmbar, linhas violeta e anéis mono. Elas substituem os antigos
  fundos desenhados por código e são os papéis de parede embutidos do sistema. Padrão: a águia.
- As imagens vêm no app (no módulo `core`), então aparecem para todo mundo e funcionam sem precisar
  de permissão de armazenamento.
- Informações do sistema (Configurações → Sobre) e README agora mostram o Instagram do autor.

### Localizar (novo app)
- Busca strings dentro de arquivos e arquivos pelo nome (ex.: `login=`), com um filtro único:
  Ambos, só Conteúdo ou só Nome.
- Ignora maiúsculas (opcional), aceita expressão regular e filtro por extensão; percorre subpastas.
- Resultados mostram o trecho que casou e a linha; abrem no Editor (texto) ou na pasta (Arquivos).
- O motor de busca mora no `core` e é reaproveitado em três lugares:
  - o app **Localizar**;
  - o botão **"Localizar aqui"** no Gerenciador de arquivos (abre o app já na pasta atual);
  - o comando **`find`** no Terminal (`find [-n|-c|-r|-s] <texto>`), estilo grep.

### Atualizador (novo app)
- A parte de atualizar virou um app próprio, pequeno e sempre presente: confere os catálogos,
  atualiza os apps do Freedom e instala apps oficiais e da comunidade.
- Só precisa de internet (não pede acesso a todos os arquivos), então entra no perfil Mínimo.
- O catálogo e a instalação de pacotes passaram para o módulo `core`, compartilhados com o Instalador.
- "Verificar atualizações" nas Configurações agora abre o Atualizador (cai no Instalador se não existir).

### Instalador
- Três perfis de instalação: Mínimo (launcher, configurações e Atualizador), Completo (todos os apps
  oficiais) e Personalizado (você escolhe cada app). Um app obrigatório que não está instalado continua
  marcado em qualquer perfil.
- Nova tela **Sistema instalado com sucesso!**, que também aparece ao abrir o Instalador com o Freedom
  já instalado:
  - **Desinstalar instalador**: a Freedom Store assume as atualizações. O botão antigo não abria a tela do
    Android por falta de uma permissão; corrigido.
  - **Desinstalar sistema**: remove todos os apps do Freedom, um por um, e avisa se há senhas no Cofre.
    A pasta Freedom fica no aparelho.
  - **Reinstalar sistema (restaurar padrão)**: salva um backup, limpa as configurações e instala de novo
    os seus apps. O backup pode ser restaurado em Configurações > Backup e restauração.

## 0.3.0

### Busca universal
- A busca do menu agora encontra apps, configurações (tema, papel de parede, idioma…), arquivos
  (na pasta Freedom e em Downloads) e oferece rodar o texto como comando no terminal.
- Ignora maiúsculas e acentos: "configuracoes" encontra "Configurações".
- Arquivos de texto abrem no Editor; os outros abrem a pasta no app Arquivos.

### Auditor web (novo app)
- Analisa um site de forma passiva (uma visita, como qualquer navegador) e dá nota de A+ a F.
- Verifica HTTPS e redirecionamento, versão do TLS, cifra, certificado (validade, chave, assinatura),
  HSTS, CSP, proteção contra clickjacking, nosniff, Referrer-Policy, CORS, cookies e versões expostas.
- Cada problema vem com a correção sugerida; o relatório pode ser copiado.

### Cofre (novo app)
- Cofre de senhas offline com senha mestra: AES-256-GCM, chave PBKDF2-SHA256 (150.000 rodadas).
- Gerador de senhas, busca, copiar com limpeza automática da área de transferência em 30 s.
- Tranca ao sair do app ou após 5 min, bloqueia prints, espera crescente após senha errada.
- Backup criptografado em `Freedom/backups` e importação.

### Antivírus (novo app)
- Examina o armazenamento interno, pendrives e cartões SD (ou qualquer pasta escolhida) em busca de malware.
- Malware conhecido: compara o SHA-256 de cada arquivo com a base do MalwareBazaar (chave grátis),
  listas próprias e o arquivo de teste EICAR. A base fica compacta (8 bytes por assinatura).
- Arquivos suspeitos: programa disfarçado de foto/PDF, extensão dupla, autorun.inf e vírus de atalho de
  pendrive, macros do Office, APK disfarçado e apps com permissões de trojan bancário/espião.
- Quarentena (com restaurar), apagar, ignorar e relatório em `Freedom/scanner/reports`.

### Gravador USB (novo app)
- Cria pendrive bootável a partir de uma ISO Linux, via OTG e sem root: fala direto com o pendrive
  (USB Mass Storage / SCSI) e grava bloco a bloco, como o `dd`.
- Mostra velocidade e tempo restante, pode cancelar e confere o pendrive depois de gravar.
- Avisa quando a ISO não tem registro de boot (ex.: ISOs do Windows, que não funcionam assim).

### Catálogos da comunidade
- Instalador > Catálogos da comunidade…: adicione o link do `index.json` de outra pessoa e os apps dela
  aparecem em "Apps da comunidade", com o nome do catálogo e um aviso de que o Freedom não os revisa.
- Segurança: só links https, nomes de pacote oficiais (`com.arend.freedom.*`) são bloqueados e apps da
  comunidade nunca vêm marcados por padrão. Guia em `docs/CREATING_APPS.md`.

### Backup e restauração
- Configurações > Backup e restauração: salva tema, papel de parede, área de trabalho, widgets, apps do menu,
  idioma e temas próprios num .zip em `Freedom/backups` (imagens de papel de parede são opcionais).
- Restaurar só escreve em `config/`, `themes/` e `wallpapers/`; o resto do zip é ignorado.

## 0.2.0

### Área de trabalho
- Ícones na área de trabalho: arrastar para mover, soltar um app sobre outro cria uma pasta.
- Fixar apps na barra de tarefas.
- Widgets: relógio, monitor do sistema no estilo conky (bateria, armazenamento, RAM e tempo ligado) e nota rápida.

### Visual
- 8 temas: Águia, Brasa, Matrix, Carmim, Violeta, Oceano, Âmbar e Mono.
- 6 papéis de parede desenhados pelo app nas cores do tema (Águia, Grade, Circuito, Horizonte, Radar e Minimalista), com prévia nas Configurações.

### Terminal
- Integração com o Termux: `tx <comando>`, `tx -t <comando>`, `termux` e `termux setup`.
- Comando desconhecido sugere rodar no Termux.
- `sh` encerra sozinho comandos que não terminam (30 s) e não trava mais no Android 7.

### Correções
- Data e hora seguem o idioma escolhido no Freedom sem precisar reabrir o app.
- As versões dos apps passam a ser 0.2.x.

## 0.1.0

- Primeira versão: launcher com barra de status e barra de tarefas, menu de apps, terminal, Configurações,
  Instalador, Hash, Editor, Arquivos, WebApp e tela de bloqueio opcional.
