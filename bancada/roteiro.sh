#!/usr/bin/env bash
# O que a bancada mede. Uso: roteiro.sh voz | gemma | ritmo | outros | final
set -uo pipefail
B=$PWD/build/bancada; HF=https://huggingface.co; mkdir -p m cache; T=4
baixar() { [ -s "m/$3" ] || curl -fsSL --retry 3 -o "m/$3" "$HF/$1/resolve/main/$2"; ls -la "m/$3" | awk '{print "arquivo",$NF,$5}'; }
P=app/src/main/assets/prompts/revisao.txt; C=bancada/casos.tsv

case "${1:-voz}" in
voz)
  curl -fsSL --retry 3 -o fleurs.tgz "$HF/datasets/google/fleurs/resolve/main/data/pt_br/audio/test.tar.gz"
  curl -fsSL --retry 3 -o fleurs.tsv "$HF/datasets/google/fleurs/resolve/main/data/pt_br/test.tsv"
  mkdir -p wav && tar xzf fleurs.tgz -C wav
  sudo apt-get install -y -q ffmpeg > /dev/null
  awk -F'\t' '!v[$1]++' fleurs.tsv | head -${FRASES:-60} | while IFS=$'\t' read -r id arq bruto texto resto; do
    o=$(find wav -name "$arq" | head -1); [ -n "$o" ] || continue
    ffmpeg -nostdin -loglevel error -y -i "$o" -ar 16000 -ac 1 -c:a pcm_s16le "wav/c-$arq" && printf '%s\t%s\n' "wav/c-$arq" "$texto"
  done > lista.tsv
  printf '%s\t%s\n' app/src/main/assets/benchmark/alienista.wav "as crônicas da vila de itaguaí dizem que em tempos remotos vivera ali um certo médico o doutor simão bacamarte filho da nobreza da terra e o maior dos médicos do brasil de portugal e das espanhas" >> lista.tsv
  wc -l lista.tsv
  for q in q4_0 q4_k q8_0; do baixar ggml-org/parakeet-GGUF ggml-parakeet-tdt-0.6b-v3-$q.bin pk-$q.bin; "$B" asr parakeet m/pk-$q.bin $T lista.tsv; done
  "$B" asr parakeet m/pk-q8_0.bin 2 lista.tsv | tail -1
  baixar Koptev/parakeet-ultra-ggml ggml-parakeet-ultra-q8_0.bin ultra-q8.bin; "$B" asr parakeet m/ultra-q8.bin $T lista.tsv
  baixar ggerganov/whisper.cpp ggml-large-v3-turbo-q5_0.bin turbo.bin; "$B" asr whisper m/turbo.bin $T lista.tsv
  baixar ggerganov/whisper.cpp ggml-small-q8_0.bin small.bin; "$B" asr whisper m/small.bin $T lista.tsv | tail -1
  ;;
gemma)
  baixar ggml-org/gemma-4-E2B-it-GGUF gemma-4-E2B-it-Q4_0.gguf g4.gguf
  baixar ggml-org/gemma-4-E2B-it-GGUF mtp-gemma-4-E2B-it-Q4_0.gguf mtp.gguf
  "$B" llm m/g4.gguf - $T $P $C cache simples
  "$B" llm m/g4.gguf - $T $P $C cache semmtp quieto
  "$B" llm m/g4.gguf m/mtp.gguf $T $P $C cache semcopia quieto
  "$B" llm m/g4.gguf m/mtp.gguf $T $P $C cache tudo
  ls -la cache | tail -4
  baixar unsloth/gemma-4-E2B-it-qat-GGUF gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf qat4.gguf
  baixar unsloth/gemma-4-E2B-it-qat-GGUF mtp-gemma-4-E2B-it.gguf mtpq.gguf
  "$B" llm m/qat4.gguf m/mtpq.gguf $T $P $C cache tudo
  baixar unsloth/gemma-4-E2B-it-qat-GGUF gemma-4-E2B-it-qat-UD-Q2_K_XL.gguf qat2.gguf
  "$B" llm m/qat2.gguf m/mtpq.gguf $T $P $C cache tudo
  ;;
ritmo)
  # O que limita a leitura do texto? Compara opções do motor com o mesmo modelo.
  baixar ggml-org/gemma-4-E2B-it-GGUF gemma-4-E2B-it-Q4_0.gguf g4.gguf
  for k in ON OFF; do
    cmake -S third_party/llama.cpp -B b-$k -G Ninja -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=ON -DGGML_OPENMP=OFF -DGGML_CPU_KLEIDIAI=$k -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF -DLLAMA_OPENSSL=OFF > /dev/null
    ninja -C b-$k llama-bench 2>&1 | tail -1
    echo "== kleidiai=$k"
    b-$k/bin/llama-bench -m m/g4.gguf -t 4 -p 4,8,12,64,256 -n 32 -ub 256 -fa 0,1 -r 2 2>/dev/null | grep -E "pp|tg|test"
    b-$k/bin/llama-bench -m m/g4.gguf -t 4 -p 256 -n 32 -ub 256 -fa 1 -ctk f32 -ctv f32 -r 2 2>/dev/null | grep -E "pp|tg"
    b-$k/bin/llama-bench -m m/g4.gguf -t 4 -pg 1024,32 -p 0 -n 0 -ub 256 -fa 0,1 -r 1 2>/dev/null | grep -E "pp"
  done
  grep -iE "sve|i8mm|dotprod" b-ON/CMakeCache.txt | head
  ;;
final)
  # O que o app faz de verdade: regras exatas, instruções atuais, cópia + acelerador.
  C=bancada/casos-escritos.tsv
  baixar unsloth/gemma-4-E2B-it-qat-GGUF gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf g4.gguf
  baixar unsloth/gemma-4-E2B-it-qat-GGUF mtp-gemma-4-E2B-it.gguf mtp.gguf
  "$B" llm m/g4.gguf m/mtp.gguf $T $P $C cache tudo
  "$B" llm m/g4.gguf m/mtp.gguf $T $P $C cache tudo quieto
  "$B" llm m/g4.gguf - $T $P $C cache semmtp quieto
  printf '%s\t%s\n' app/src/main/assets/benchmark/alienista.wav "as crônicas da vila de itaguaí dizem que em tempos remotos vivera ali um certo médico o doutor simão bacamarte filho da nobreza da terra e o maior dos médicos do brasil de portugal e das espanhas" > lista.tsv
  for q in q8_0 q4_0; do baixar ggml-org/parakeet-GGUF ggml-parakeet-tdt-0.6b-v3-$q.bin pk-$q.bin; "$B" asr parakeet m/pk-$q.bin $T lista.tsv; "$B" asr parakeet m/pk-$q.bin $T lista.tsv; done
  ;;
outros)
  baixar unsloth/Qwen3.5-2B-GGUF Qwen3.5-2B-Q4_0.gguf q2.gguf; "$B" llm m/q2.gguf - $T $P $C cache simples quieto; "$B" llm m/q2.gguf - $T $P $C cache tudo
  baixar LiquidAI/LFM3-1.7B-GGUF LFM3-1.7B-QAD-Q4_0.gguf lfm.gguf; "$B" llm m/lfm.gguf - $T $P $C cache simples quieto; "$B" llm m/lfm.gguf - $T $P $C cache tudo
  baixar ggml-org/Qwen3.5-0.8B-GGUF Qwen3.5-0.8B-Q4_0.gguf q08.gguf; "$B" llm m/q08.gguf - $T $P $C cache tudo
  baixar ibm-granite/granite-4.2-3b-GGUF granite-4.2-3b-Q4_0.gguf gr.gguf; "$B" llm m/gr.gguf - $T $P $C cache tudo
  ;;
esac
