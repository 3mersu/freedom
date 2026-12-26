# Perguntas frequentes

## Preciso de root?

Não. O Freedom foi feito para funcionar **sem root**. Isso traz alguns limites (veja abaixo), mas
mantém o aparelho simples e seguro.

## Quais são os limites sem root?

- As **barras do sistema** ficam escondidas no modo imersivo, mas voltam por um instante quando você
  desliza da borda.
- A **tela de bloqueio** e as **Configurações do Android** não podem ser substituídas.
- O Android **pede confirmação** para instalar cada app.
- A barra de tarefas só conhece os apps abertos **pelo próprio Freedom** — o Android não deixa um app
  comum saber quais outros estão abertos.
- Em pentest: dá para fazer scan TCP/UDP, DNS, HTTP, wordlists e hashes. **Não** dá para modo monitor
  de Wi-Fi nem pacotes raw.

## O Freedom esconde meus outros apps?

Não. Os apps do Android continuam no launcher padrão. O Freedom é uma tela inicial alternativa; você
troca entre ela e a do Android quando quiser (menu → **Sair do Freedom**).

## Funciona em qualquer celular?

A partir do **Android 7.0**. Foi pensado para rodar bem em um celular secundário: APKs de ~1 MB,
wallpapers carregados no tamanho da tela e um **Modo leve** que desliga animações (liga sozinho em
aparelhos com menos de 3 GB de RAM).

## É seguro? De onde vêm os apps?

Todo o código é aberto e os APKs oficiais são compilados pelo **GitHub Actions** a cada commit. A
[Freedom Store](apps/updater.md) confere se cada APK baixado é mesmo do pacote anunciado no catálogo.
Apps de **catálogos da comunidade** não são revisados pelo Freedom — a loja avisa isso.

## Perdi a senha mestra do Vault. E agora?

Não há recuperação. O [Vault](apps/vault.md) é criptografado com a sua senha mestra; sem ela, ninguém
abre o conteúdo. Guarde-a em lugar seguro.

## O instalador dá erro de rede. Por quê?

O instalador e a loja baixam do GitHub, o que exige o repositório **público**. Confira também a sua
conexão. Se persistir, veja a release [Nightly](https://github.com/3mersu/freedom/releases/tag/nightly)
e instale os APKs à mão (veja [Instalação](instalacao.md)).

## Posso usar essas ferramentas em qualquer rede/alvo?

Use só nos **seus próprios** sistemas e redes, ou em alvos para os quais você tem **autorização**. As
ferramentas são para estudo e testes legítimos.

## Isso é o Kali Linux?

Não. O Freedom é **inspirado** no visual das distros de pentest, mas é um sistema próprio, com arte
própria (a águia, não o dragão) e sem relação com a OffSec nem com o projeto Kali.
