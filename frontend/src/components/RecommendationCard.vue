<script setup lang="ts">
import type { Candidate } from '../api/types'
import { BASIS_LABEL, CATEGORY_ICON, checkedAtLabel, STATUS_LABEL } from '../lib/format'
import { useWorkspace } from '../stores/workspace'

const props = defineProps<{ candidate: Candidate; stale: boolean }>()
const ws = useWorkspace()

const basisClass = { CONFIRMED: 'ok', INFERRED: 'accent', ESTIMATED: 'warn' } as const
</script>

<template>
  <div :class="['card', { stale: props.stale }]">
    <div class="head">
      <span class="no">{{ candidate.displayNo }}</span>
      <strong>{{ CATEGORY_ICON[candidate.category] }} {{ candidate.place.name }}</strong>
      <span v-if="candidate.status !== 'SUGGESTED'" class="chip ok">{{ STATUS_LABEL[candidate.status] }}</span>
    </div>
    <p v-if="props.stale" class="chip warn">이전 조건 기준 추천</p>
    <ul class="reasons">
      <li v-for="r in candidate.reasons" :key="r.observationRef">
        <span :class="['chip', basisClass[r.basis]]">{{ BASIS_LABEL[r.basis] }}</span>
        <span>{{ r.claim }}</span>
        <details>
          <summary>근거</summary>
          <p class="small">{{ r.evidence.summary }}</p>
          <p class="small muted">
            {{ checkedAtLabel(r.evidence.checkedAt) }} 확인 ·
            <a :href="r.evidence.sourceUrl" target="_blank" rel="noopener noreferrer">출처 열기</a>
          </p>
        </details>
      </li>
    </ul>
    <ul v-if="candidate.notes.length" class="notes small">
      <li v-for="n in candidate.notes" :key="n">{{ n }}</li>
    </ul>
    <div class="actions">
      <a v-if="candidate.place.link" :href="candidate.place.link" target="_blank" rel="noopener noreferrer" class="small"
        >장소 링크</a
      >
      <a v-if="candidate.bookingLink" :href="candidate.bookingLink" target="_blank" rel="noopener noreferrer" class="small"
        >예약 페이지</a
      >
      <button
        v-if="candidate.status === 'SUGGESTED'"
        class="primary select"
        :disabled="ws.running"
        @click="ws.select(candidate, 'SELECTED')"
      >
        선택
      </button>
    </div>
  </div>
</template>

<style scoped>
.card {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: var(--radius);
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.card.stale {
  opacity: 0.6;
}

.head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.no {
  display: inline-grid;
  place-items: center;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--surface-2);
  font-size: 12px;
  font-weight: 700;
}

.reasons,
.notes {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  gap: 6px;
}

.reasons li {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 2px 8px;
  align-items: start;
}

details {
  grid-column: 2;
}

summary {
  font-size: 12px;
  color: var(--muted);
  cursor: pointer;
}

details p {
  margin: 4px 0 0;
}

.notes li {
  color: var(--warn);
}

.notes li::before {
  content: '확인 필요 · ';
  font-weight: 600;
}

.actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.select {
  margin-left: auto;
}
</style>
