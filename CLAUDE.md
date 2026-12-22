# CLAUDE.md: memória do projeto "Teclado do Fernando Godinho"

Leia este arquivo inteiro antes de mudar qualquer coisa. Ele resume o que existe, por que foi feito
assim e como continuar. O histórico de cada sessão está em `tools/DIARIO.md`.
Ao terminar uma sessão de trabalho, **atualize este arquivo e o diário**.

## O produto

- Teclado Android (IME) com ditado por voz que vira texto revisado em português. **Tudo no aparelho.**
- Dono: Fernando Godinho (GitHub `maisumfernando`). Público: brasileiros, divulgado no canal dele no YouTube.
- Nome do app: "Teclado do Fernando Godinho", traduzido em ~75 idiomas mantendo o nome intacto
  (`app/src/main/res/values-*/strings.xml` e `fastlane/metadata/android/*/title.txt`, limite de 30 caracteres).
- O projeto não aceita colaboradores externos: só o dono e o Claude (inclusive no Claude Duet). Aviso no README e em `CONTRIBUTING.md`.
- Licença: Apache 2.0 (`LICENSE`, `LICENCAS-DE-TERCEIROS.md`).
- Prioridades do dono, em ordem: **segurança/privacidade**, facilidade e prazer de uso, qualidade do português,
  rodar na maioria dos Androids (inclusive Huawei com EMUI/Android 12), inovação.
- Família: mesmo estilo do [FG Launcher](https://github.com/maisumfernando/fg-launcher) (temas, fontes Red Hat, ícones
  Phosphor, README e site). Mudou lá, avalie mudar aqui.
- Textos em português direto, frases curtas, sem travessão e sem jargão de marketing.

## Estado atual

- Versão: veja `version.properties`. `versionCode = major*10000 + minor*100 + patch`.
- Pacote `com.fernandogodinho.teclado`, minSdk 26, targetSdk 36, só arm64-v8a.
- Aparelho do dono: Huawei Pura 80 Pro (EMUI, Kirin 9020 com SMT). Usou a 1.x com Whisper Large v3 Turbo + Gemma 4 E2B e
  achou lento. **A 2.0 ainda não foi testada no celular dele**: peça os números do "Teste de velocidade".
- Ramo principal: `main`. Trabalho em `melhorias/<versão>`.

## Estrutura

```
app/src/main/cpp/
  core/                           motor em C++, sem Android: também é usado pela bancada
    cpu.*                         núcleos físicos rápidos, pool de threads próprio, prioridade da voz sobre o texto
    asr.*, unit_parakeet, unit_whisper   Parakeet e Whisper com a mesma interface, cancelamento por bilhete
    llm.*                         geração com instruções salvas em disco (KV), rascunho por modelo auxiliar (MTP)
                                  ou por cópia do texto (copy_drafter.h, só para quem não tem auxiliar)
  motor.cmake, CMakeLists.txt     um único ggml (do llama.cpp), variantes de CPU ARM escolhidas em runtime,
                                  sem OpenMP, sem KleidiAI, flags de hardening. Biblioteca: libteclado.so
  jni_*.cpp                       ponte com o Kotlin (entradas validadas)
app/src/main/java/com/fernandogodinho/teclado/
  core/                           Settings (DataStore), SecureHttp (ÚNICA porta para a internet), LocalNetwork
                                  (endereços privados, usado pela TV), ProjectInfo, DeviceProfile, OemTips,
                                  VocabularyStore, SnippetStore, ComposerHandoff
  engine/                         EngineManager (carrega, aquece e descarrega), SpeechEngine, TextEngine, NativeBridge,
                                  SpokenForms (números, dinheiro, horas, correções e pontuação falada, por regras),
                                  Quick (frase já limpa, emenda de trechos, vocabulário por som), TranscriptCleaner,
                                  Prompts (lê assets/prompts/revisao.txt), TextPolisher, TextTools, SpokenText
                                  (códigos, senhas, e-mails), Benchmark e BenchmarkRunner
  dictation/                      Recorder, Segmenter (VAD e cortes), DictationSession (rascunhos ao vivo, revisão
                                  enquanto a pessoa fala, modos TEXT/CODE/CODE_ALNUM/SECRET/ADDRESS/INSTRUCTION)
  ime/Field.kt                    o texto do campo lembrado pelo teclado: nenhuma tecla espera o aplicativo
  ime/KeyboardController.kt       toda a edição de texto; ime/ui/ só desenha
  ime/ui/                         KeyboardRoot (barra), KeyGrid (teclas num Canvas só), DictationPanel, Panels,
                                  WritingToolsPanel, SmartPanels, Kit (peças comuns), KeyboardTheme
  ime/smart/, ime/suggest/        calculadora, conversor, lembretes, dados sensíveis; dicionário e deslize
  tv/                             Teclado na TV (Google TV, Samsung, LG, Roku), só rede local
  models/                         ModelCatalog (embutido + catálogo online validado), ModelRepository, download
  updates/UpdateChecker.kt        versão nova e modelos novos (só avisa; nunca instala)
  ui/                             aplicativo de configuração; ui/theme tem FgTheme (gerado), Theme e Ic (gerado)
app/src/main/assets/prompts/      instruções e exemplos da revisão, lidos pelo app e pela bancada
app/src/test, app/src/testDebug   testes JVM e capturas de tela (Roborazzi) em app/build/screenshots/
bancada/                          mede modelos fora do celular com o mesmo motor
catalog/models.json               catálogo online, lido do ramo main; só ADICIONA modelos
docs/                             site (vai para o ramo gh-pages)
tools/                            ícones, capturas, imagens do site, teste no emulador, certificado, diário
third_party/                      submódulos fixados: whisper.cpp v1.9.5, llama.cpp b12068
```

## Regras de segurança (não negociáveis)

1. O código do teclado (pacote `ime`, `dictation`, `engine`) **nunca** acessa a rede. Toda conexão com a internet
   passa por `core/SecureHttp.kt`, com lista de destinos permitidos (Hugging Face e, no GitHub, só repositórios de `maisumfernando`) verificada em cada redirecionamento. A única
   exceção é o pacote `tv` (Teclado na TV), que só fala com endereços **privados** da rede local
   (`core/LocalNetwork.requireLocal`) e só envia o texto da tela "Digitar na TV" para uma TV pareada.
2. Nenhum log com texto do usuário. Release remove `Log.v/d/i`.
3. Campos de senha e "sem aprendizado personalizado" (`privateField`): sem aprendizado, sugestões, histórico,
   emojis recentes, prévia de tecla nem cópia do texto do campo na memória (`Field.remember = false`). Senha usa `FLAG_SECURE`. Ditado de senha: sem IA, mascarado, com confirmação.
4. Modelos: commit fixo + SHA-256 + marcador `.verified`. Catálogo online só adiciona, com validação estrita
   (`ModelCatalog.parseRemote`). Nunca baixar nada sem ação do usuário.
5. Nenhuma chave/segredo no repositório. Assinatura vem de *secrets* do GitHub (`TECLADO_KEYSTORE_BASE64`,
   `TECLADO_KEYSTORE_PASSWORD`, alias `teclado`). Certificado oficial (SHA-256):
   `F0:16:1C:1E:FF:9B:C0:9F:30:BB:D7:A9:68:A6:DD:63:73:E0:92:BD:7C:38:BF:79:F8:64:D7:DB:A1:D7:99:07`
6. Nada de SDKs de analytics, anúncios, Firebase, WebView ou bibliotecas de rede extras. O app não tem
   `REQUEST_INSTALL_PACKAGES`.
7. Dependências novas exigem atualizar `gradle/verification-metadata.xml` (comando abaixo). Actions do GitHub
   sempre fixadas por SHA.
8. Site: sem recursos de terceiros (fontes hospedadas no próprio site), CSP restritiva, sem scripts nem estilos inline.

## Como compilar e testar

O contêiner do Claude não alcança o Android SDK nem o Maven: **quem compila é o GitHub Actions**.

- `.github/workflows/compilar.yml` (main e `melhorias/**`): testes, telas e APK assinado. As telas saem em base64 no registro
  da etapa "Telas no registro"; recupere com `gh api repos/maisumfernando/fg-teclado/actions/jobs/<id>/logs` e
  `python3 tools/ler_capturas.py registro.txt pasta`.
- `.github/workflows/emulador.yml` (ramos `emulador/**`): instala a versão de ensaio (igual à publicada, com R8) num celular
  emulado x86_64 e usa o teclado de verdade: digita, dita `files/ditado.wav` no lugar do microfone, revisa e roda o teste
  de velocidade com os modelos reais (`tools/emulador.py`).
  Um ramo como `emulador/ditado+digitar` roda só essas partes (digitar, ditado, microfone, velocidade, download).
  Os tempos do emulador não valem para um celular: ele desenha a tela no processador, e os threads da IA esperam uns pelos outros
  (com 4 threads o primeiro rascunho levou 29 s; com 2, 2 s). Por isso `files/nucleos` limita a IA a dois núcleos nesse teste.
  Leia o resumo com as linhas CERTO e ERRADO no fim do registro. **Rode antes de publicar**: em 2026-12 ele achou uma falha que
  derrubava todo ditado e que nenhum teste de unidade via.
- `.github/workflows/bancada.yml` (ramos `bancada/<parte>`): mede modelos num servidor ARM (`bancada/roteiro.sh`).
  Mudou `assets/prompts/revisao.txt` ou `SpokenForms`? Rode `bancada/final` e leia as respostas.
- Lógica pura dá para testar aqui com `kotlinc` (pelo npm ou GitHub) e um JUnit de mentira.

```bash
./gradlew :app:testDebugUnitTest                 # lógica e telas
./gradlew :app:assembleRelease                   # APK (assinado com a chave de debug se não houver a oficial)
# Dependência nova: regere a verificação com um cache VAZIO (um cache antigo esconde entradas e a CI falha)
GRADLE_USER_HOME=/tmp/gradle-limpo ./gradlew --write-verification-metadata sha256 help :app:assembleRelease :app:testDebugUnitTest
python3 tools/imagens_do_site.py app/build/screenshots   # atualiza as imagens do site e do README
```

## Publicação e versões

1. Atualize `version.properties` e escreva a seção `## X.Y.Z, AAAA-MM-DD` no topo do `CHANGELOG.md`. O primeiro parágrafo
   aparece no aviso de versão nova dentro do app.
2. Leve para `main`. Se a tag `vX.Y.Z` não existe e os testes passam, o workflow confere o certificado
   (`tools/certificado.txt`) e cria o lançamento com o APK, o SHA-256 e `versao.json`.
3. O app instalado lê `releases/latest/download/versao.json` e avisa.

- Os secrets de assinatura existem (a CI publicou a 1.2.0). A chave é do dono; nunca peça nem abra.
- `Teclado-do-Fernando-Godinho.apk` tem nome fixo: `releases/latest/download/` sempre leva à versão mais nova.
- Site: `docs/` em `https://maisumfernando.github.io/fg-teclado/`. O Pages serve o ramo `gh-pages`, e `site.yml` troca o conteúdo dele
  a cada mudança em `docs/` no `main`. O app não depende do site.
- O repositório se chamava `C-` até 22/12/2026. Os endereços antigos de `github.com` redirecionam; os de `github.io`, não.
- O Claude não consegue mudar as configurações do repositório (ramo padrão, descrição) nem apagar ramos: peça ao dono.

## Atualizar modelos (sem nova versão do app)

Edite `catalog/models.json` em `main` (incremente `catalogVersion`). Cada entrada precisa de:
`id, kind (speech|text), name, badge, description, repo (org confiável), revision (commit de 40 hex),
file (.bin para voz, .gguf para texto), size, sha256, license, minRamGb, quality, speed` e, opcionais,
`family` (whisper|parakeet, só voz) e `supersedes` (ids que o novo modelo substitui).
Pegue commit, tamanho e SHA-256 pela API do Hugging Face (`/api/models/<repo>` e `/tree/main`).
Organizações aceitas: ggerganov, ggml-org, unsloth, Qwen, google, openai (`ModelCatalog.trustedOrgs`).

## Medições que decidiram a 2.0 (Neoverse-N2, 4 threads, dezembro de 2026)

- Voz, 61 frases em português: Parakeet v3 q8 20x tempo real e 4,9% de erro (q4: 14x, 4,6%); Whisper small 5x e 8,9%;
  Whisper Large v3 Turbo 0,6x e 18,5%, porque o contexto de áudio reduzido o fazia repetir frases (desligado para ele).
- Texto: Gemma 4 E2B QAT + auxiliar 39,6 tokens/s; o Q4_0 antigo sem auxiliar, 20,4. Qwen 3.5 2B troca fatos, LFM3 1.7B
  troca a pessoa gramatical, Qwen 0.8B inventa, Gemma Q2 inventa.
- Atenção flash na CPU corta pela metade a leitura com contexto longo (67 contra 35 tokens/s): desligada. KleidiAI não ganha
  do ggml puro: desligado. Copiar do texto junto com o auxiliar atrapalha (46% de acerto contra 73%).

## Decisões importantes (e por quê)

- whisper.cpp compilado contra o ggml do llama.cpp: uma só cópia do ggml, sem conflito de símbolos,
  e as duas IAs ganham as variantes de CPU. A API do ggml usada pelo whisper é compatível (só adições).
- `extractNativeLibs=true` (useLegacyPackaging): o ggml procura as variantes de CPU numa pasta.
- Sem composing text: o teclado comita direto e acompanha a palavra atual; menos bugs em apps diversos.
- Revisão: o que dá para fazer com regra exata (`SpokenForms`) acontece antes da IA; a IA recebe exemplos por estilo, e o
  começo fixo da conversa fica avaliado em memória e em disco (`no_backup/instrucoes/*.kv`).
- O último trecho ditado nunca é revisado antes da hora: a frase seguinte pode corrigi-lo.
- Ditado que termina sem o seu campo na tela vai para `pendingDictation` (chip na barra), nunca para outro campo.
- Saída da IA validada; se suspeita, usa a limpeza por regras (`TranscriptCleaner.basicPolish`).
- Segurar espaço = trackpad (pedido do dono, como no iPhone; dois dedos selecionam). Ditado só pelo
  microfone (toque, ou segure o microfone para falar). Segurar emoji = trocar de teclado. Setas só são
  enviadas quando há texto naquela direção (evita o app mudar o foco para outro campo).
- Deslize: começa quando o dedo sai de uma letra e anda mais que ~0,85 tecla (antes disso vale o toque e o
  "deslizar para corrigir"). `SwipeDecoder` reamostra o traço e o caminho ideal de cada palavra (48 pontos),
  soma distância de posição + forma e subtrai a frequência; candidatos só com a 1ª e a última tecla perto do
  início e do fim. Teste com deslizes simulados: ~98% de acerto em 1º lugar. A palavra entra com espaço;
  as alternativas ficam na barra; apagar logo depois remove a palavra. Desligado em campos de senha.
- Temas: `ui/theme/FgTheme.kt`, gerado das paletas do FG Launcher, vale para o teclado e para o app. `ThemeContrastTest`
  reprova qualquer par de cores abaixo do WCAG (texto 4,5:1, ícones 3:1).
- As bordas do teclado (barra de navegação, furo da câmera) vêm de `TecladoIme.readEdges`, não do `WindowInsets` do Compose:
  ele segura as bordas enquanto a janela entra, e o teclado abria por baixo da barra e pulava na primeira letra.
- A posição do cursor que vem no `EditorInfo` só vale em `onStartInput`. Em `onStartInputView` o Android pode repetir a de quando o
  campo ganhou o foco (`KeyboardController.onFieldFocused`).
- A revisão é preparada (instruções lidas e salvas) logo depois do download e ao trocar de estilo (`EngineManager.prepareRevision`).
- Ferramentas de IA nunca alteram o texto direto: o resultado vai para `ToolResult`/painel de prévia
  (substituir, inserir abaixo, copiar, descartar). Ferramentas de resposta usam só a mensagem que o
  usuário copiou (`clipboard.recent()`), nunca leem outros apps.
- Teclado na TV: Google TV usa o protocolo do app Google TV (pareamento por código, chave no Keystore);
  Samsung/LG usam WebSocket com autorização na TV (token/client-key salvos em `tvs.json`); Roku usa ECP.
  Certificados TLS da TV são fixados no primeiro uso. Hisense VIDAA e Panasonic não são suportadas.
- Altura do teclado: 100% = tamanho máximo e padrão (escala 70–100%, chave `keyboard_height_v2`). A altura
  cheia de cada fileira acompanha a tela (`fullRowHeight`: 6,6% da altura, entre 52 e 64 dp; paisagem menor).
- Tema do app: `TecladoTheme` envolve tudo num `Surface` (sem ele, Text sem cor saía preto no modo escuro).
- Teste de velocidade: um modelo carregado por vez (`withDedicatedSpeech/Text`), áudio e ditado fixos,
  precisão = 1 − WER contra o texto de referência. O tempo de espera simula os cortes nas pausas (~8 s) e
  soma a revisão (leitura + escrita em tokens/s). Modelos não baixados são estimados a partir do medido mais
  parecido (`BenchmarkMath.relativeCost`). Resultados em `files/benchmark.json`.
- UI do app e do teclado está em português direto no código (Compose). Só o nome do app é traduzido.

## Ideias e pendências (backlog)

- **Teclado na TV nunca foi testado com uma TV real**: os protocolos foram conferidos byte a byte contra
  as definições/implementações de referência (androidtvremote2, samsungtvws, aiowebostv), mas peça ao dono
  para testar com a TV TCL dele e, se possível, Samsung/LG. Ajustar mensagens de erro conforme o retorno.
- Do documento de sugestões do dono, ficaram para depois: previsão de frases (bigramas aprendidos, opt-in),
  busca semântica nas respostas salvas (precisa de modelo de embeddings local), OCR de imagem escolhida
  pelo usuário (sem ML Kit, que envia métricas) e tradução com modelo dedicado (hoje a tradução usa o LLM).

- Pedir ao dono os números do "Teste de velocidade" no Pura 80 Pro e calibrar `relativeCost` e
  `ModelCatalog.recommended` com dados reais (e de celulares de 3 e 4 GB).
- Parakeet Ultra (Moondream) errou menos na medição (3,6%), mas a conversão disponível é de uma pessoa física, sem
  procedência que dê para conferir. Usar quando uma organização confiável publicar, ou converter do original na CI.
- Previsão da próxima palavra (precisa de uma lista de bigramas com licença aberta).
- Testar em outros aparelhos (Samsung, celulares simples) e ajustar tempos.
- Traduzir a interface (mover textos para `strings.xml`).
- Deslize: medir com uso real e ajustar pesos (`PRIOR_WEIGHT`, forma × posição).
- Layouts de outros idiomas, armeabi-v7a.
- Aceleração por GPU/NPU (OpenCL Adreno, Vulkan) com fallback seguro.
- Publicar na Google Play/AppGallery (metadados em `fastlane/metadata/android`).
