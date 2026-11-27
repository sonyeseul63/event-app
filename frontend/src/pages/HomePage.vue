<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'

import { api, ApiRequestError } from '../api/client'

const router = useRouter()
const memberId = ref('')
const starting = ref(false)
const error = ref<string | null>(null)

async function start() {
  starting.value = true
  error.value = null
  try {
    const id = memberId.value.trim() ? Number(memberId.value) : undefined
    const { sessionId } = await api.createSession(id)
    await router.push(`/sessions/${sessionId}`)
  } catch (e) {
    error.value = e instanceof ApiRequestError ? e.message : '서버에 연결하지 못했어요. 백엔드가 실행 중인지 확인해 주세요.'
  } finally {
    starting.value = false
  }
}
</script>

<template>
  <main class="home">
    <h1>기념일 준비 도우미</h1>
    <p class="muted">
      약속 장소와 시간, 취향을 대화로 알려 주세요. 꽃다발·케이크·식당 후보를 찾아 이유와 근거 링크로 보여 드리고,
      고른 곳으로 언제 픽업하면 되는지 계산해 드려요.
    </p>
    <form @submit.prevent="start">
      <label class="small muted">
        회원 번호 (선택)
        <input v-model="memberId" inputmode="numeric" placeholder="예: 1" />
      </label>
      <button class="primary" :disabled="starting">{{ starting ? '준비 중…' : '새 준비 시작하기' }}</button>
    </form>
    <p v-if="error" class="error">{{ error }}</p>
  </main>
</template>

<style scoped>
.home {
  max-width: 560px;
  margin: 12vh auto;
  padding: 0 20px;
}

h1 {
  font-size: 28px;
  margin-bottom: 8px;
}

form {
  display: flex;
  gap: 12px;
  align-items: end;
  margin-top: 24px;
}

label {
  display: grid;
  gap: 4px;
}

input {
  font: inherit;
  padding: 6px 10px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--surface);
  color: var(--text);
  width: 120px;
}

.error {
  color: var(--danger);
}
</style>
