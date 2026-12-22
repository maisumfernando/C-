# Licenças de terceiros

O Teclado do Fernando Godinho é distribuído sob a [Licença Apache 2.0](LICENSE). Ele usa os trabalhos abaixo, cada um com a sua própria licença.

| Trabalho | Uso no projeto | Licença |
| --- | --- | --- |
| whisper.cpp e llama.cpp (ggml-org) | Motor que roda os modelos no celular, em `third_party/` | MIT |
| Jetpack Compose, AndroidX (Google) | Interface | Apache 2.0 |
| Kotlin, kotlinx.coroutines (JetBrains) | Linguagem e bibliotecas | Apache 2.0 |
| Silero VAD | Percebe quando a pessoa está falando | MIT |
| FrequencyWords, de Hermit Dave | Listas de palavras em `app/src/main/assets/dict/` | CC BY-SA 4.0 |
| emoji-test.txt, do Unicode | Lista de emojis | Unicode License v3 |
| Phosphor Icons | Ícones, convertidos para Compose por `tools/gerar_icones.py` | MIT |
| Red Hat Display e Red Hat Text | Fontes do aplicativo e do site | SIL Open Font License 1.1 |
| “O Alienista”, de Machado de Assis, na leitura de Leni para o LibriVox | Quinze segundos usados no teste de velocidade | Domínio público |

## Modelos de IA

O aplicativo baixa os modelos do Hugging Face quando a pessoa pede. Eles não fazem parte deste repositório nem do APK.

| Modelo | De quem | Licença |
| --- | --- | --- |
| Parakeet TDT 0.6B v3 | NVIDIA, convertido pelo projeto ggml | CC BY 4.0 |
| Whisper | OpenAI | MIT |
| Gemma 4 E2B | Google, convertido pela Unsloth e pelo projeto ggml | Apache 2.0 |
| Qwen 3.5 | Alibaba | Apache 2.0 |

## Phosphor Icons (MIT)

Copyright (c) 2023 Phosphor Icons

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

## Red Hat Display e Red Hat Text (OFL 1.1)

Copyright 2021 The Red Hat Project Authors. As fontes podem ser usadas e redistribuídas nos termos da [SIL Open Font License 1.1](https://openfontlicense.org).
