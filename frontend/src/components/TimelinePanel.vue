<script setup lang="ts">
import { computed, ref } from 'vue'

import type { Candidate, Category } from '../api/types'
import {
  BOOKING_STATUS_LABEL,
  CATEGORY_ICON,
  CATEGORY_LABEL,
  checkedAtLabel,
  dateLabel,
  hhmm,
  stepLabel,
  stepSourceLabel,
} from '../lib/format'
import { useWorkspace } from '../stores/workspace'
import ConfirmDialog from './ConfirmDialog.vue'
import ItineraryMap from './ItineraryMap.vue'

const ws = useWorkspace()
const confirming = ref<Candidate | null>(null)

const itinerary = computed(() => ws.server?.itinerary ?? null)
const hasWarnings = computed(() => itinerary.value?.steps.some((s) => s.warnings.length) ?? false)

const slots = computed(() =>
  ws.categories.map((cat: Category) => ({ cat, chosen: ws.chosen[cat] ?? null })),
)

/** 결정 창 기본값: 일정의 권장 시각 (식당은 약속 시각) */
function suggestedTime(c: Candidate): string {
  if (c.scheduledTime) return hhmm(c.scheduledTime.value)
  const step = itinerary.value?.steps.find((s) => s.category === c.category && s.time)
  return step ? hhmm(step.time) : ''
}

function dotClass(kind: string, source: string) {
  return [kind === 'ARRIVE' ? 'arrive' : '', source === 'USER_CONFIRMED' ? 'fixed' : '']
}
</script>

<template>
  <aside class="panel timeline-panel">
    <p class="panel-label">A DAY TO REMEMBER</p>
    <div class="title">
      <h2>나의 일정</h2>
      <span v-if="itinerary" :class="['badge', hasWarnings || itinerary.partial ? 'warn' : 'ok']">
        {{ hasWarnings ? '확인할 점 있음' : itinerary.partial ? '일부 미확인' : '계산됨' }}
      </span>
    </div>

    <p v-if="!itinerary" class="muted small-p">
      약속 시각을 알려 주고 후보를 고르면, 약속 시각에서 거꾸로 픽업 시각을 계산해 드려요.
    </p>
    <ol v-else class="timeline">
      <li v-for="(s, i) in itinerary.steps" :key="i">
        <span :class="['dot', ...dotClass(s.kind, s.timeSource)]" />
        <div>
          <p class="time">
            {{ s.time ? hhmm(s.time) : '시각 미확인' }}
            <span class="source">{{ stepSourceLabel(s) }}</span>
          </p>
          <p class="what">{{ s.category ? CATEGORY_ICON[s.category] + ' ' : '' }}{{ stepLabel(s) }}</p>
          <p v-if="s.basis.length" class="basis">{{ s.basis.join(' · ') }}</p>
          <p v-for="w in s.warnings" :key="w" class="warning"><span class="badge warn">확인 필요</span> {{ w }}</p>
        </div>
      </li>
    </ol>
    <p v-if="itinerary?.partial" class="muted small-p">
      이동시간을 확인하지 못한 구간이 있어요. 그 구간의 숫자는 추정하지 않았어요.
    </p>

    <hr />

    <h3>내 선택</h3>
    <p v-if="!slots.length" class="muted small-p">아직 준비할 항목이 없어요.</p>
    <div v-for="{ cat, chosen } in slots" :key="cat" class="slot">
      <p class="slot-head">{{ CATEGORY_ICON[cat] }} {{ CATEGORY_LABEL[cat] }}</p>
      <template v-if="chosen">
        <p class="slot-name">
          <strong>{{ chosen.place.name }}</strong>
          <span v-if="chosen.status === 'CONFIRMED'" class="badge ok">결정함</span>
          <span v-else-if="chosen.status === 'NEEDS_REVIEW'" class="badge warn">재확인 필요</span>
          <span v-else class="badge brand">선택함</span>
        </p>
        <p v-if="chosen.scheduledTime" class="small-p">
          {{ cat === 'RESTAURANT' ? '예약' : '픽업' }} {{ hhmm(chosen.scheduledTime.value) }}
          <span v-if="chosen.scheduledTime.source === 'USER_CONFIRMED'" class="badge ok">내가 예약·주문함</span>
        </p>
        <p v-if="chosen.status === 'CONFIRMED'" class="muted small-p">결정은 예약이 아니에요. 예약·주문은 링크에서 직접 진행해 주세요.</p>
        <p v-if="chosen.status === 'NEEDS_REVIEW'" class="muted small-p">바뀐 조건과 맞지 않을 수 있어요.</p>

        <div class="slot-actions">
          <template v-if="chosen.status === 'SELECTED'">
            <button class="primary pill small-btn" @click="confirming = chosen">이걸로 결정</button>
            <button class="pill small-btn" @click="ws.select(chosen, 'SUGGESTED')">선택 취소</button>
          </template>
          <template v-else-if="chosen.status === 'NEEDS_REVIEW'">
            <button class="pill small-btn" @click="ws.select(chosen, 'SELECTED')">그래도 유지</button>
            <button class="pill small-btn" @click="ws.activeCategory = cat">다른 후보 보기</button>
          </template>
          <template v-else>
            <button class="pill small-btn" @click="confirming = chosen">시간 입력·수정</button>
            <button class="pill small-btn" @click="ws.select(chosen, 'SELECTED')">결정 취소</button>
          </template>
        </div>
        <div class="slot-links">
          <a v-if="chosen.place.link" class="map-link" :href="chosen.place.link" target="_blank" rel="noopener noreferrer"
            >장소 링크</a
          >
          <a v-if="chosen.bookingLink" class="map-link" :href="chosen.bookingLink" target="_blank" rel="noopener noreferrer"
            >예약 페이지</a
          >
          <button
            v-if="chosen.bookingLink"
            class="text check"
            :disabled="ws.checkingBooking !== null"
            @click="ws.checkBooking(chosen)"
          >
            {{ ws.checkingBooking === chosen.id ? '예약 페이지 확인 중…' : '예약 가능 시간 확인' }}
          </button>
        </div>

        <p v-if="chosen.bookingLink && !ws.bookingChecks[chosen.id]" class="muted small-p">
          <span class="badge warn">확인 필요</span> 예약 가능 시간은 예약 페이지에서 확인해 주세요.
        </p>
        <div v-if="ws.bookingChecks[chosen.id]" class="booking" role="status">
          <template v-for="r in [ws.bookingChecks[chosen.id]!]" :key="r.checkedAt">
            <p class="booking-title">
              {{ checkedAtLabel(r.checkedAt) }}에 확인한
              {{ r.requestedDate ? dateLabel(r.requestedDate) : '' }} 예약 가능 시간
            </p>
            <div v-if="r.timeOptions.length" class="times">
              <span v-for="t in r.timeOptions" :key="t" class="chip">{{ t }}</span>
            </div>
            <p v-else class="small-p">
              <span class="badge warn">{{ BOOKING_STATUS_LABEL[r.status] ?? r.status }}</span>
            </p>
            <ul v-if="r.products.length" class="products">
              <li v-for="p in r.products" :key="p.link">
                <a :href="p.link" target="_blank" rel="noopener noreferrer">{{ p.name }}</a>
                <span v-if="p.price" class="muted"> · {{ p.price }}</span>
              </li>
            </ul>
            <p class="muted small-p">{{ r.message }}</p>
            <a v-if="r.sourceUrl" class="map-link" :href="r.sourceUrl" target="_blank" rel="noopener noreferrer"
              >예약 페이지로 이동</a
            >
          </template>
        </div>
      </template>
      <p v-else class="muted small-p">추천 후보에서 골라 주세요.</p>
    </div>
    <p v-if="ws.notice" class="notice-box" role="status">{{ ws.notice }}</p>

    <hr />
    <ItineraryMap />

    <ConfirmDialog
      v-if="confirming"
      :candidate="confirming"
      :suggested="suggestedTime(confirming)"
      @close="confirming = null"
    />
  </aside>
</template>

<style scoped>
.title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
}

.title h2 {
  margin: 0;
}

.small-p {
  font-size: 0.85rem;
  line-height: 1.6;
  margin: 4px 0;
}

.timeline {
  list-style: none;
  margin: 0;
  padding: 0 0 0 4px;
}

.timeline li {
  display: grid;
  grid-template-columns: 14px 1fr;
  gap: 12px;
  position: relative;
  padding-bottom: 18px;
}

.timeline li:not(:last-child)::before {
  content: '';
  position: absolute;
  left: 6px;
  top: 16px;
  bottom: 0;
  border-left: 1px solid var(--border);
}

.dot {
  width: 13px;
  height: 13px;
  border-radius: 50%;
  border: 2px solid var(--primary);
  background: #fff;
  margin-top: 5px;
}

.dot.arrive,
.dot.fixed {
  background: var(--primary);
}

.timeline p {
  margin: 0;
}

.time {
  font-weight: 700;
  font-size: 0.95rem;
}

.source {
  font-weight: 500;
  font-size: 0.75rem;
  color: var(--muted);
  margin-left: 4px;
}

.what {
  font-weight: 600;
  font-size: 0.9rem;
}

.basis {
  font-size: 0.78rem;
  color: var(--muted);
  line-height: 1.5;
}

.warning {
  font-size: 0.8rem;
  color: var(--warn);
  margin-top: 4px !important;
}

hr {
  border: none;
  border-top: 1px solid var(--border);
  margin: 20px 0;
}

h3 {
  margin-bottom: 10px;
}

.slot {
  border: 1px solid var(--border);
  border-radius: 14px;
  padding: 12px 14px;
  margin-bottom: 10px;
}

.slot-head {
  font-size: 0.8rem;
  font-weight: 700;
  margin: 0 0 4px;
}

.slot-name {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: 0;
}

.slot-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.slot-links {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 8px;
}

.check {
  font-size: 0.85rem;
  color: var(--map-link);
  text-decoration: underline;
  text-underline-offset: 4px;
}

.booking {
  background: var(--surface);
  border-radius: 10px;
  padding: 10px 12px;
  margin-top: 10px;
}

.booking-title {
  font-size: 0.82rem;
  font-weight: 600;
  margin: 0 0 6px;
}

.times {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.times .chip {
  background: #fff;
  border: 1px solid var(--border);
}

.products {
  margin: 8px 0 0;
  padding-left: 16px;
  font-size: 0.82rem;
}
</style>
