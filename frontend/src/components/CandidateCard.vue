<script setup lang="ts">
import { computed } from 'vue'

import type { Basis, Candidate } from '../api/types'
import { BASIS_LABEL, CATEGORY_ICON, checkedAtLabel, FIT_LABEL, STATUS_LABEL } from '../lib/format'
import { useWorkspace } from '../stores/workspace'

const props = defineProps<{ candidate: Candidate; stale: boolean }>()
const ws = useWorkspace()

const BASIS_CLASS: Record<Basis, string> = { CONFIRMED: 'ok', INFERRED: 'brand', ESTIMATED: 'warn' }
const BASIS_HINT: Record<Basis, string> = {
  CONFIRMED: '출처에 적힌 사실',
  INFERRED: '사진·리뷰를 보고 AI가 판단',
  ESTIMATED: '경로·문구로 계산한 추정치',
}
const chosen = computed(() => ['SELECTED', 'CONFIRMED', 'NEEDS_REVIEW'].includes(props.candidate.status))
const statusClass = computed(() =>
  props.candidate.status === 'CONFIRMED' ? 'ok' : props.candidate.status === 'NEEDS_REVIEW' ? 'warn' : 'brand',
)
</script>

<template>
  <article :class="['card', { chosen, stale }]">
    <div class="visual" aria-hidden="true">
      <span class="no">추천 {{ candidate.displayNo }}</span>
      <span class="icon">{{ CATEGORY_ICON[candidate.category] }}</span>
    </div>
    <div class="body">
      <div class="badges">
        <span v-if="candidate.status !== 'SUGGESTED'" :class="['badge', statusClass]">
          {{ candidate.status === 'NEEDS_REVIEW' ? '새 조건으로 재확인 필요' : STATUS_LABEL[candidate.status] }}
        </span>
        <span
          v-if="candidate.preferenceFit"
          :class="['badge', candidate.preferenceFit === 'MATCH' ? 'ok' : candidate.preferenceFit === 'PARTIAL' ? 'brand' : 'plain']"
          :title="candidate.preferenceFit === 'MATCH' ? '사진으로 취향을 확인했어요' : '사진으로 취향을 확인하지 못해 순서를 낮췄어요. 확인 필요 메모를 봐 주세요'"
          >{{ FIT_LABEL[candidate.preferenceFit] }}</span
        >
        <span v-if="stale" class="badge plain">이전 조건 기준 추천</span>
      </div>
      <h3>{{ candidate.place.name }}</h3>
      <p v-if="candidate.place.address" class="muted address">{{ candidate.place.address }}</p>
      <p v-if="candidate.openingHours" class="hours">
        <span class="badge plain">영업</span> {{ candidate.openingHours.raw }}
        <small>(조회 시점 기준)</small>
      </p>

      <ul class="reasons">
        <li v-for="r in candidate.reasons" :key="r.observationRef">
          <span :class="['badge', BASIS_CLASS[r.basis]]" :title="BASIS_HINT[r.basis]">{{ BASIS_LABEL[r.basis] }}</span>
          <div>
            <p class="claim">{{ r.claim }}</p>
            <details>
              <summary>근거 보기</summary>
              <div class="evidence">
                <p>{{ r.evidence.summary }}</p>
                <p class="muted">
                  {{ BASIS_HINT[r.basis] }} · {{ checkedAtLabel(r.evidence.checkedAt) }} 확인 ·
                  <a :href="r.evidence.sourceUrl" target="_blank" rel="noopener noreferrer">출처 열기</a>
                </p>
              </div>
            </details>
          </div>
        </li>
      </ul>

      <ul v-if="candidate.notes.length" class="notes">
        <li v-for="n in candidate.notes" :key="n"><span class="badge warn">확인 필요</span> {{ n }}</li>
      </ul>

      <div class="links">
        <a v-if="candidate.place.link" class="map-link" :href="candidate.place.link" target="_blank" rel="noopener noreferrer"
          >네이버 지도에서 보기</a
        >
        <a v-if="candidate.bookingLink" class="map-link" :href="candidate.bookingLink" target="_blank" rel="noopener noreferrer"
          >예약 페이지</a
        >
      </div>

      <div class="actions">
        <button
          v-if="candidate.status === 'SUGGESTED'"
          class="primary pill small-btn"
          @click="ws.select(candidate, 'SELECTED')"
        >
          선택
        </button>
        <span v-else class="picked">✓ 나의 일정에 담았어요</span>
        <button
          v-if="candidate.status === 'SUGGESTED' || candidate.status === 'SELECTED'"
          class="text small-btn"
          @click="ws.select(candidate, 'REJECTED')"
        >
          제외
        </button>
      </div>
    </div>
  </article>
</template>

<style scoped>
.card {
  border: 1px solid var(--border);
  border-radius: var(--radius);
  overflow: hidden;
  background: #fff;
}

.card.chosen {
  border: 1.5px solid var(--primary);
}

.card.stale {
  opacity: 0.6;
}

.visual {
  position: relative;
  height: 92px;
  background: #eef1ed;
  display: grid;
  place-items: center;
}

.card.chosen .visual {
  background: #f9d5dc;
}

.icon {
  font-size: 2.6rem;
}

.no {
  position: absolute;
  left: 14px;
  top: 14px;
  background: #fff;
  border-radius: 99px;
  padding: 5px 11px;
  font-size: 0.75rem;
  font-weight: 700;
}

.body {
  padding: 18px 22px 20px;
}

.badges {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.badges:empty {
  display: none;
}

h3 {
  font-size: 1.15rem;
  margin-bottom: 4px;
}

.address {
  font-size: 0.85rem;
  margin-bottom: 6px;
}

.hours {
  font-size: 0.85rem;
  margin-bottom: 6px;
}

.reasons,
.notes {
  list-style: none;
  padding: 0;
  margin: 12px 0 0;
  display: grid;
  gap: 10px;
}

.reasons {
  border-top: 1px solid var(--border);
  padding-top: 12px;
}

.reasons li {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 10px;
  align-items: start;
}

.claim {
  margin: 0;
  font-size: 0.92rem;
  line-height: 1.55;
}

summary {
  font-size: 0.8rem;
  color: var(--muted);
  cursor: pointer;
  margin-top: 2px;
}

.evidence {
  background: var(--surface);
  border-radius: 10px;
  padding: 10px 12px;
  margin-top: 6px;
  font-size: 0.82rem;
}

.evidence p {
  margin: 0;
  line-height: 1.6;
}

.evidence a {
  color: var(--map-link);
  font-weight: 600;
}

.notes li {
  font-size: 0.85rem;
  color: var(--warn);
}

.links {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  margin-top: 14px;
}

.actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 14px;
}

.picked {
  color: #c72747;
  font-weight: 600;
  font-size: 0.85rem;
}
</style>
