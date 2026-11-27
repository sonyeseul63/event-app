<script setup lang="ts">
import { onMounted, ref } from 'vue'

import type { Candidate } from '../api/types'
import { CATEGORY_ICON, CATEGORY_LABEL } from '../lib/format'
import { useWorkspace } from '../stores/workspace'

const props = defineProps<{ candidate: Candidate; suggested: string }>()
const emit = defineEmits<{ close: [] }>()
const ws = useWorkspace()

const dialog = ref<HTMLDialogElement | null>(null)
const time = ref(props.suggested)
const arranged = ref(props.candidate.scheduledTime?.source === 'USER_CONFIRMED')
const saving = ref(false)
const kind = props.candidate.category === 'RESTAURANT' ? '예약' : '픽업'

onMounted(() => dialog.value?.showModal())

async function save() {
  saving.value = true
  await ws.select(props.candidate, 'CONFIRMED', time.value || undefined, time.value ? arranged.value : false)
  saving.value = false
  emit('close')
}
</script>

<template>
  <dialog ref="dialog" aria-labelledby="confirm-title" @close="emit('close')">
    <form @submit.prevent="save">
      <p class="panel-label">{{ CATEGORY_ICON[candidate.category] }} {{ CATEGORY_LABEL[candidate.category] }} 결정</p>
      <h2 id="confirm-title">{{ candidate.place.name }}</h2>
      <p class="muted lead">
        결정하면 조건이 바뀌어도 이 {{ CATEGORY_LABEL[candidate.category] }}는 다시 찾지 않아요.
      </p>

      <label class="field">
        <span>{{ kind }} 시각 <small>(선택)</small></span>
        <input v-model="time" type="time" />
      </label>
      <p v-if="suggested" class="muted hint">일정 기준 권장 시각 {{ suggested }} 을 미리 채워 두었어요.</p>

      <label :class="['check', { disabled: !time }]">
        <input v-model="arranged" type="checkbox" :disabled="!time" />
        <span>이 시간으로 {{ kind === '예약' ? '예약' : '예약·주문' }}했어요</span>
      </label>
      <p class="notice-box">
        체크하면 이 시각을 고정해서 나머지 일정을 다시 계산해요. 실제 예약 여부는 확인하지 않으니, 예약·주문은 링크에서
        직접 진행해 주세요.
      </p>

      <div class="actions">
        <button type="button" class="pill" @click="emit('close')">취소</button>
        <button class="primary pill" :disabled="saving">{{ saving ? '저장 중…' : '이걸로 결정' }}</button>
      </div>
    </form>
  </dialog>
</template>

<style scoped>
dialog {
  border: none;
  border-radius: var(--radius);
  width: min(420px, calc(100vw - 32px));
  padding: 26px;
  box-shadow: 0 20px 50px #0000002e;
}

dialog::backdrop {
  background: rgb(34 34 34 / 0.4);
}

h2 {
  margin-bottom: 6px;
}

.lead {
  font-size: 0.88rem;
  margin-bottom: 18px;
}

.field {
  display: grid;
  gap: 8px;
  font-weight: 600;
  font-size: 0.9rem;
}

input[type='time'] {
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 12px 14px;
  font-size: 1rem;
}

.hint {
  font-size: 0.8rem;
  margin: 6px 0 14px;
}

.check {
  display: flex;
  gap: 10px;
  align-items: center;
  font-weight: 600;
  font-size: 0.92rem;
}

.check.disabled {
  color: var(--muted);
}

.check input {
  width: 18px;
  height: 18px;
  accent-color: var(--primary);
}

.notice-box {
  font-size: 0.8rem;
}

.actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
