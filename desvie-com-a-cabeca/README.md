# Desvie com a Cabeça
Jogo para Fire TV Stick em que a cabeça, vista pela câmera do celular, desvia das paredes.

## Situação
- [x] 1. Esqueleto: TV com menu e QR Code; celular abre a tela inicial
- [ ] 2. Conexão  [ ] 3. Movimento  [ ] 4. Jogo  [ ] 5. Polimento

## Instalar
Baixe os APKs na release `desvie`. Fire Stick: app Downloader ou `adb install desvie-tv.apk`. Celular: instalação normal.

## Decisões
- Java sem bibliotecas de interface; código comum em `comum/`.
- minSdk 23 (TV) e 24 (celular); chave debug guardada no cache do Actions.
- O `build.yml` do Lume passou a ignorar esta pasta.
