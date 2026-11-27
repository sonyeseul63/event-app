<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'

import type { Candidate, Message } from '../api/types'
import { useWorkspace } from '../stores/workspace'
import Composer from './Composer.vue'
import RecommendationCard from './RecommendationCard.vue'

const ws = useWorkspace()
const list = ref<HTMLElement | null>(null)

function cardsOf(m: Message): Candidate[] {
  const all = ws.server?.candidates ?? {}
  return m.candidateIds.map((id) => all[id]).filter((c): c is Candidate => !!c && c.status !== 'REJECTED')
}

/** 카드가 만들어진 뒤 조건이 바뀌었으면 "이전 조건 기준"으로 흐리게 표시한다 (§6.3). */
function stale(c: Candidate): boolean {
  return c.status === 'SUGGESTED' && c.evaluatedConstraintVersion < (ws.server?.constraints.version ?? 0)
}

watch(
  () => [ws.server?.messages.length, ws.server?.progress],
  async () => {
    await nextTick()
    list.value?.scrollTo({ top: list.value.scrollHeight, behavior: 'smooth' })
  },
)
</script>

<template>
  <section class="chat-panel">
    <div ref="list" class="messages">
      <p v-if="!ws.server?.messages.length" class="empty muted">
        예) "12월 5일 저녁 6시에 강남역에서 친구 생일 모임이 있어. 파스텔톤 케이크랑 꽃다발 찾아줘"
      </p>
      <article v-for="m in ws.server?.messages" :key="m.id" :class="['msg', m.role.toLowerCase()]">
        <p class="bubble">{{ m.text }}</p>
        <div v-if="m.role === 'ASSISTANT' && cardsOf(m).length" class="cards">
          <RecommendationCard v-for="c in cardsOf(m)" :key="c.id" :candidate="c" :stale="stale(c)" />
        </div>
      </article>
      <p v-if="ws.running" class="progress" role="status">
        <span class="dot" />{{ ws.server?.progress ?? '처리 중' }}
      </p>
    </div>
    <p v-if="ws.error" class="error small">{{ ws.error }}</p>
    <Composer />
  </section>
</template>

<style scoped>
.chat-panel {
  display: flex;
  flex-direction: column;
  background: var(--bg);
}

.messages {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.empty {
  margin: auto;
  max-width: 420px;
  text-align: center;
}

.msg {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-width: 760px;
}

.msg.user {
  align-self: flex-end;
  align-items: flex-end;
}

.bubble {
  margin: 0;
  padding: 10px 14px;
  border-radius: var(--radius);
  background: var(--surface);
  border: 1px solid var(--border);
  white-space: pre-wrap;
}

.msg.user .bubble {
  background: var(--accent);
  border-color: var(--accent);
  color: #fff;
}

.cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 10px;
}

.progress {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--muted);
  margin: 0;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--accent);
  animation: pulse 1s ease-in-out infinite;
}

@keyframes pulse {
  50% {
    opacity: 0.3;
  }
}

.error {
  margin: 0;
  padding: 6px 20px;
  color: var(--danger);
}
</style>
