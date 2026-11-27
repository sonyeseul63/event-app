<script setup lang="ts">
import { ref } from 'vue'

import { useWorkspace } from '../stores/workspace'

const ws = useWorkspace()
const text = ref('')

async function submit() {
  const value = text.value
  if (!value.trim() || ws.running || ws.sending) return
  text.value = ''
  await ws.send(value)
}

function onKey(e: KeyboardEvent) {
  // Enter 전송, Shift+Enter 줄바꿈, 한글 조합 중에는 전송하지 않음
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault()
    void submit()
  }
}
</script>

<template>
  <form class="composer" @submit.prevent="submit">
    <textarea
      v-model="text"
      rows="2"
      maxlength="2000"
      :placeholder="ws.running ? '처리가 끝나면 보낼 수 있어요' : '조건을 말하거나 후보를 골라 주세요 (예: 2번으로 할게)'"
      @keydown="onKey"
    />
    <button v-if="ws.running" type="button" @click="ws.cancel()">중지</button>
    <button v-else class="primary" :disabled="!text.trim() || ws.sending">보내기</button>
  </form>
</template>

<style scoped>
.composer {
  display: flex;
  gap: 8px;
  padding: 12px 20px;
  border-top: 1px solid var(--border);
  background: var(--surface);
}

textarea {
  flex: 1;
  font: inherit;
  resize: none;
  padding: 8px 12px;
  border: 1px solid var(--border);
  border-radius: var(--radius);
  background: var(--bg);
  color: var(--text);
}

button {
  align-self: flex-end;
}
</style>
