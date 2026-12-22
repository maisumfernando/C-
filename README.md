<p align="center"><img src="docs/assets/marca.svg" width="86" alt=""></p>
<h1 align="center">Teclado do Fernando Godinho</h1>
<p align="center">Teclado gratuito e de código aberto para Android que escreve o que você fala.<br>A voz e a revisão do português rodam no próprio celular, sem internet.</p>
<p align="center"><a href="https://maisumfernando.github.io/fg-teclado/"><b>Site e instalação</b></a> · <a href="https://github.com/maisumfernando/fg-teclado/releases/latest/download/Teclado-do-Fernando-Godinho.apk"><b>Baixar o APK</b></a></p>

![O teclado ouvindo, escrevendo e com as teclas à mostra](docs/assets/capa.webp)

## O que ele tem

**Ditado ao vivo.** As palavras aparecem enquanto você fala. Ao terminar, o texto já entra no campo com pontuação, sem "né", sem repetições e com a última versão do que você corrigiu no meio da frase. "Mil trezentos e cinquenta reais" vira R$ 1.350,00; "às três e meia", 3h30.

**Revisão do português.** Um modelo de linguagem acerta crase, concordância e regência em três estilos: norma-padrão, natural e mensagem. Dá para desligar e usar só a limpeza por regras.

**Ferramentas de IA.** Mais formal, mais curto, virar e-mail, resumir, responder à mensagem copiada, traduzir ou o que você pedir por voz. O resultado aparece antes, para você decidir se troca.

**Digitação.** Correção de acentos e de letras trocadas, sugestões, escrita por deslize, trackpad na barra de espaço, modo de uma mão, emojis e área de transferência.

**Códigos, endereços e senhas.** Em campos de código, "quatro, oito, dois" vira 482. Senhas soletradas ficam ocultas, não passam pela IA e só entram depois de confirmadas.

**Aparência.** Os quinze temas do [FG Launcher](https://github.com/maisumfernando/fg-launcher), cada um claro e escuro, mais um neutro e um de alto contraste.

**Na TV.** O texto digitado ou ditado no celular aparece na TV: Google TV, Samsung, LG e Roku.

## Quanto demora

Medido em um servidor ARM com quatro núcleos, cada versão com os modelos que ela recomendava. Ainda não são tempos de celular: o teste de velocidade do aplicativo mostra os números do seu celular e escolhe o melhor ajuste para o processador dele.

| | Versão 1.2 | Versão 2.0 |
| --- | --- | --- |
| Transcrever 1 minuto de fala | 96 s | 3 s |
| Revisar um ditado comum, em média | 3,0 s | 1,3 s |
| Preparar a revisão ao abrir o modelo | 35 s | 0,02 s |

O preparo de 35 s agora acontece uma vez só, em 11 s, e fica salvo.

## Instalar

1. No celular, baixe o [APK](https://github.com/maisumfernando/fg-teclado/releases/latest/download/Teclado-do-Fernando-Godinho.apk) e abra o arquivo. O Android pede para autorizar a instalação por esse aplicativo.
2. Abra o teclado e siga os quatro passos da tela: ativar, escolher, permitir o microfone e baixar os modelos (3,3 GB, de preferência no Wi-Fi).

Funciona do Android 8 em diante, em celulares de 64 bits. Para a revisão por IA, o ideal são 8 GB de memória; com 4 GB dá para usar o ditado com a limpeza por regras.

### Conferir o arquivo

Os APKs são compilados pelo GitHub Actions a partir deste código e assinados com a chave do projeto, que não fica no repositório. A impressão digital do certificado (SHA-256) é:

```
F0:16:1C:1E:FF:9B:C0:9F:30:BB:D7:A9:68:A6:DD:63:73:E0:92:BD:7C:38:BF:79:F8:64:D7:DB:A1:D7:99:07
```

## Limites conhecidos

- O Parakeet, modelo de voz recomendado, entende 25 idiomas europeus. Para os outros, há o Whisper, bem mais lento.
- Nomes próprios raros podem sair errados. O vocabulário pessoal ensina a grafia.
- Em campos de senha, os celulares Huawei e Honor abrem o teclado do fabricante até a pessoa desligar o "Teclado seguro".
- O Android não informa ao teclado qual site está aberto. O modo privado automático funciona em abas anônimas e em aplicativos conhecidos, não por site.
- TVs Hisense com VIDAA e Panasonic não são compatíveis.

## Compilar

Precisa do JDK 17, do Android SDK 36, do NDK 28.2.13676358 e do CMake 3.31.6.

```bash
git clone --recursive https://github.com/maisumfernando/fg-teclado
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

`app/` é o aplicativo, `docs/` é o site e `bancada/` mede os modelos fora do celular com o mesmo motor. O [teste no emulador](tools/emulador.py) usa o teclado de verdade: digita, dita uma gravação e revisa com os modelos reais. A arquitetura está em [CLAUDE.md](CLAUDE.md).

Achou um problema? [Abra um relato](https://github.com/maisumfernando/fg-teclado/issues).

## Privacidade

O que você fala e escreve não vai para a internet. O texto só sai do celular se você usar a função de digitar na TV, pelo Wi-Fi de casa. Sem conta, sem anúncios e sem coleta de dados. A [página de privacidade](https://maisumfernando.github.io/fg-teclado/privacidade.html) lista cada conexão que o aplicativo faz, e [SECURITY.md](SECURITY.md) explica as proteções.

## Apoiar

O projeto é gratuito. Quem quiser pode apoiar o canal [Fernando Godinho](https://www.youtube.com/results?search_query=Fernando+Godinho) com um Pix para `fjgs@outlook.com`.

## Colaboradores

Este projeto não aceita colaboradores externos. Só Fernando Godinho e o Claude, inclusive no Claude Duet, trabalham neste código.

## Licença

[Apache 2.0](LICENSE). Os trabalhos de terceiros estão em [LICENCAS-DE-TERCEIROS.md](LICENCAS-DE-TERCEIROS.md). Nomes de marcas pertencem aos seus donos; o projeto não tem vínculo com nenhuma delas.
