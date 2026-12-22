#!/usr/bin/env bash
# Primeira etapa: descobrir arquivos, tamanhos e somas SHA-256 dos candidatos.
set -uo pipefail
listar() {
  echo "== $1"
  curl -fsS "https://huggingface.co/api/models/$1" | python3 -c "import json,sys; d=json.load(sys.stdin); print('commit',d['sha'],'licenca',(d.get('cardData') or {}).get('license'),'downloads',d.get('downloads'))" || return
  curl -fsS "https://huggingface.co/api/models/$1/tree/main?recursive=true" | python3 -c "
import json,sys
for f in json.load(sys.stdin):
    if f['path'].endswith(('.gguf','.bin','.nemo','.safetensors')): print('  ',f['path'],f['size'],(f.get('lfs') or {}).get('oid',''))"
}
for r in ggml-org/parakeet-GGUF moondream/parakeet-ultra Koptev/parakeet-ultra-ggml ggml-org/gemma-4-E2B-it-GGUF unsloth/gemma-4-E2B-it-qat-GGUF unsloth/gemma-4-E2B-it-qat-mobile-GGUF ggml-org/gemma-4-E2B-it-qat-GGUF google/gemma-4-E2B-it-qat-q4_0-gguf unsloth/Qwen3.5-2B-GGUF ggml-org/Qwen3.5-0.8B-GGUF LiquidAI/LFM3-1.7B-GGUF ggml-org/LFM3-1.7B-GGUF ibm-granite/granite-4.2-3b-GGUF; do listar "$r"; done
lscpu | grep -E "Model name|Flags" | cut -c1-300; nproc; free -g | head -2
