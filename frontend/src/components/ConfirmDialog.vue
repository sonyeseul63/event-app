<script setup lang="ts">
import { onMounted, ref } from 'vue'

import type { Candidate } from '../api/types'
import { CATEGORY_LABEL } from '../lib/format'
import { useWorkspace } from '../stores/workspace'

const props = defineProps<{ candidate: Candidate; suggested: string }>()
const emit = defineEmits<{ close: [] }>()
const ws = useWorkspace()

const dialog = ref<HTMLDialogElement | null>(null)
const time = ref(props.suggested)
const arranged = ref(props.candidate.scheduledTime?.source === 'USER_CONFIRMED')
const saving = ref(false)

onMounted(() => dialog.value?.showModal())

async function save() {
  saving.value = true
  await ws.select(props.candidate, 'CONFIRMED', time.value || undefined, time.value ? arranged.value : false)
  saving.value = false
  emit('close')
}
</script>

<template>
  <dialog ref="dialog" @close="emit('close')">
    <form method="dialog" @submit.prevent="save">
      <h3>{{ candidate.displayNo }}번 {{ candidate.place.name }}</h3>
      <label>
        {{ candidate.category === 'RESTAURANT' ? '예약' : '픽업' }} 시각 (선택)
        <input v-model="time" type="time" />
      </label>
      <p v-if="suggested" class="small muted">일정 기준 권장 시각: {{ suggested }}</p>
      <label class="check">
        <input v-model="arranged" type="checkbox" :disabled="!time" />
        이 시간으로 예약·주문했어요
      </label>
      <p class="small muted">
        결정하면 조건이 바뀌어도 이 {{ CATEGORY_LABEL[candidate.category] }}는 다시 찾지 않아요. 예약은 링크에서 직접
        진행해 주세요.
      </p>
      <div class="actions">
        <button type="button" @click="emit('close')">취소</button>
        <button class="primary" :disabled="saving">결정</button>
      </div>
    </form>
  </dialog>
</template>

<style scoped>
dialog {
  border: 1px solid var(--border);
  border-radius: var(--radius);
  background: var(--surface);
  color: var(--text);
  width: min(380px, 90vw);
  padding: 20px;
}

dialog::backdrop {
  background: rgb(0 0 0 / 0.35);
}

h3 {
  margin: 0 0 12px;
}

form {
  display: grid;
  gap: 10px;
}

label {
  display: grid;
  gap: 4px;
}

label.check {
  display: flex;
  gap: 8px;
  align-items: center;
}

input[type='time'] {
  font: inherit;
  padding: 6px 10px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--bg);
  color: var(--text);
}

.actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
