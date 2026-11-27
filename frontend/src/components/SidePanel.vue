<script setup lang="ts">
import { ref } from 'vue'

import type { Candidate, Category } from '../api/types'
import { CATEGORY_ICON, CATEGORY_LABEL, dateTimeLabel, hhmm, stepLabel, stepSourceLabel } from '../lib/format'
import { useWorkspace } from '../stores/workspace'
import ConfirmDialog from './ConfirmDialog.vue'

const ws = useWorkspace()
const confirming = ref<Candidate | null>(null)
const showConstraints = ref(true)

const ALL: Category[] = ['FLOWER', 'CAKE', 'RESTAURANT']

function categories(): Category[] {
  const set = new Set(ws.server?.constraints.categories ?? [])
  for (const c of ws.candidates) if (c.status !== 'SUGGESTED' && c.status !== 'REJECTED') set.add(c.category)
  return ALL.filter((c) => set.has(c))
}

function prefs(): string[] {
  const p = ws.server?.constraints.preferences ?? {}
  return Object.entries(p).flatMap(([k, v]) =>
    v.map((x) => (k === 'COMMON' ? x : `${CATEGORY_LABEL[k as Category]}: ${x}`)),
  )
}

/** 결정 창 기본값: 일정의 권장 시각 (식당은 약속 시각) */
function suggestedTime(c: Candidate): string {
  if (c.scheduledTime) return hhmm(c.scheduledTime.value)
  const step = ws.server?.itinerary?.steps.find((s) => s.category === c.category && s.time)
  return step ? hhmm(step.time) : ''
}
</script>

<template>
  <aside class="side-panel">
    <section>
      <h2>
        <button class="link" @click="showConstraints = !showConstraints">
          {{ showConstraints ? '▾' : '▸' }} 현재 조건
        </button>
      </h2>
      <dl v-if="showConstraints" class="constraints small">
        <dt>약속</dt>
        <dd>{{ dateTimeLabel(ws.server?.constraints.appointmentAt ?? null) }}</dd>
        <dt>장소</dt>
        <dd>{{ ws.server?.constraints.meetingPlace?.name ?? '미정' }}</dd>
        <dt>출발</dt>
        <dd>
          {{ ws.server?.constraints.origin?.name ?? '미정' }}
          <span v-if="ws.server?.constraints.travelMode" class="muted">
            · {{ ws.server.constraints.travelMode === 'WALK' ? '도보' : '대중교통' }}
          </span>
        </dd>
        <dt>취향</dt>
        <dd>{{ prefs().join(', ') || '없음' }}</dd>
      </dl>
    </section>

    <section>
      <h2>준비 일정</h2>
      <p v-if="!ws.server?.itinerary" class="muted small">약속 시각을 알려 주고 후보를 고르면 픽업 시각을 계산해 드려요.</p>
      <ol v-else class="timeline">
        <li v-for="(s, i) in ws.server.itinerary.steps" :key="i">
          <span class="time">{{ hhmm(s.time) }}</span>
          <div>
            <div>
              {{ stepLabel(s) }}
              <span :class="['chip', s.timeSource === 'USER_CONFIRMED' ? 'ok' : s.timeSource === 'APPOINTMENT' ? '' : 'accent']">
                {{ stepSourceLabel(s) }}
              </span>
            </div>
            <p v-if="s.basis.length" class="small muted">{{ s.basis.join(' · ') }}</p>
            <p v-for="w in s.warnings" :key="w" class="small warn">⚠ {{ w }}</p>
          </div>
        </li>
      </ol>
      <p v-if="ws.server?.itinerary?.partial" class="small muted">일부 이동시간을 확인하지 못했어요. 숫자는 추정하지 않았어요.</p>
    </section>

    <section>
      <h2>내 선택</h2>
      <p v-if="!categories().length" class="muted small">아직 준비할 항목이 없어요.</p>
      <div v-for="cat in categories()" :key="cat" class="slot">
        <div class="slot-head">{{ CATEGORY_ICON[cat] }} {{ CATEGORY_LABEL[cat] }}</div>
        <template v-if="ws.chosen[cat]">
          <div class="slot-body">
            <strong>{{ ws.chosen[cat]!.displayNo }}번 {{ ws.chosen[cat]!.place.name }}</strong>
            <span v-if="ws.chosen[cat]!.status === 'CONFIRMED'" class="chip ok">결정함</span>
            <span v-else-if="ws.chosen[cat]!.status === 'NEEDS_REVIEW'" class="chip warn">새 조건으로 재확인 필요</span>
            <span v-else class="chip accent">선택함</span>
            <span v-if="ws.chosen[cat]!.scheduledTime" class="small muted">
              {{ hhmm(ws.chosen[cat]!.scheduledTime!.value) }}
              {{ ws.chosen[cat]!.scheduledTime!.source === 'USER_CONFIRMED' ? '(예약·주문함)' : '' }}
            </span>
          </div>
          <ul class="small reasons">
            <li v-for="r in ws.chosen[cat]!.reasons" :key="r.observationRef">
              {{ r.claim }} <a :href="r.evidence.sourceUrl" target="_blank" rel="noopener noreferrer">근거</a>
            </li>
          </ul>
          <p v-if="ws.chosen[cat]!.status === 'CONFIRMED'" class="small muted">예약·주문은 링크에서 직접 진행해 주세요.</p>
          <div class="slot-actions">
            <template v-if="ws.chosen[cat]!.status === 'SELECTED'">
              <button class="primary" @click="confirming = ws.chosen[cat]!">이걸로 결정</button>
              <button @click="ws.select(ws.chosen[cat]!, 'SUGGESTED')">선택 취소</button>
            </template>
            <template v-else-if="ws.chosen[cat]!.status === 'NEEDS_REVIEW'">
              <button @click="ws.select(ws.chosen[cat]!, 'SELECTED')">그래도 유지</button>
              <button @click="ws.select(ws.chosen[cat]!, 'SUGGESTED')">선택 취소</button>
            </template>
            <template v-else>
              <button @click="confirming = ws.chosen[cat]!">시간 바꾸기</button>
              <button @click="ws.select(ws.chosen[cat]!, 'SELECTED')">결정 취소</button>
            </template>
            <a v-if="ws.chosen[cat]!.place.link" :href="ws.chosen[cat]!.place.link!" target="_blank" rel="noopener noreferrer"
              >장소 링크</a
            >
            <button v-if="ws.chosen[cat]!.bookingLink" class="link" @click="ws.checkBooking(ws.chosen[cat]!)">
              예약 가능 시간 확인
            </button>
          </div>
        </template>
        <p v-else class="muted small">추천 대기 · 대화창의 카드에서 골라 주세요</p>
      </div>
      <p v-if="ws.notice" class="small muted notice" @click="ws.notice = null">{{ ws.notice }}</p>
    </section>

    <ConfirmDialog
      v-if="confirming"
      :candidate="confirming"
      :suggested="suggestedTime(confirming)"
      @close="confirming = null"
    />
  </aside>
</template>

<style scoped>
.side-panel {
  overflow-y: auto;
  padding: 16px 20px;
  background: var(--surface);
  display: flex;
  flex-direction: column;
  gap: 20px;
}

h2 {
  font-size: 14px;
  margin: 0 0 8px;
  color: var(--muted);
}

h2 .link {
  color: var(--muted);
  font-weight: 700;
}

.constraints {
  display: grid;
  grid-template-columns: 44px 1fr;
  gap: 4px 8px;
  margin: 0;
}

dt {
  color: var(--muted);
}

dd {
  margin: 0;
}

.timeline {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 10px;
}

.timeline li {
  display: grid;
  grid-template-columns: 52px 1fr;
  gap: 8px;
}

.time {
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.timeline p {
  margin: 2px 0 0;
}

.warn {
  color: var(--warn);
}

.slot {
  border: 1px solid var(--border);
  border-radius: var(--radius);
  padding: 10px 12px;
  margin-bottom: 10px;
}

.slot-head {
  font-weight: 700;
  margin-bottom: 6px;
}

.slot-body {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.reasons {
  margin: 6px 0;
  padding-left: 18px;
}

.slot-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.notice {
  cursor: pointer;
}
</style>
