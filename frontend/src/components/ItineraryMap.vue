<script setup lang="ts">
import 'leaflet/dist/leaflet.css'

import L from 'leaflet'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'

import type { Place } from '../api/types'
import { CATEGORY_LABEL, hhmm } from '../lib/format'
import { useWorkspace } from '../stores/workspace'

const ws = useWorkspace()
const el = ref<HTMLElement | null>(null)
const status = ref('')
let map: L.Map | null = null
let layer: L.LayerGroup | null = null
let resize: ResizeObserver | null = null
let bounds: L.LatLngBounds | null = null

interface Stop {
  no: number
  label: string
  time: string | null
  place: Place | null
}

const known = (p: Place | null | undefined): p is Place =>
  !!p && Number.isFinite(p.lat) && Number.isFinite(p.lng) && Math.abs(p.lat!) <= 85 && Math.abs(p.lng!) <= 180

/** 일정 순서대로 지도 지점을 만든다. 일정이 없으면 선택한 장소와 약속 장소만 보여준다. */
const stops = computed<Stop[]>(() => {
  const s = ws.server
  if (!s) return []
  const c = s.constraints
  const chosen = ws.chosen
  if (s.itinerary?.steps.length) {
    return s.itinerary.steps.map((step, i) => {
      let place: Place | null = null
      if (step.kind === 'DEPART') place = c.origin
      else if (step.kind === 'PICKUP' && step.category) place = chosen[step.category]?.place ?? null
      else place = step.category === 'RESTAURANT' ? (chosen.RESTAURANT?.place ?? null) : c.meetingPlace
      const label =
        step.kind === 'DEPART' ? `출발 · ${step.placeName}` : step.category ? `${CATEGORY_LABEL[step.category]} · ${step.placeName}` : `약속 · ${step.placeName}`
      return { no: i + 1, label, time: step.time, place }
    })
  }
  const out: Stop[] = []
  for (const cat of ['FLOWER', 'CAKE', 'RESTAURANT'] as const) {
    const x = chosen[cat]
    if (x) out.push({ no: out.length + 1, label: `${CATEGORY_LABEL[cat]} · ${x.place.name}`, time: null, place: x.place })
  }
  if (c.meetingPlace && !chosen.RESTAURANT) out.push({ no: out.length + 1, label: `약속 · ${c.meetingPlace.name}`, time: null, place: c.meetingPlace })
  return out
})

const located = computed(() => stops.value.filter((s) => known(s.place)))
const naverLink = (s: Stop) =>
  s.place?.link || `https://map.naver.com/p/search/${encodeURIComponent(s.place?.name ?? s.label)}`

function escapeHtml(v: string) {
  return v.replace(/[&<>"']/g, (ch) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch]!)
}

function ensureMap() {
  if (map || !el.value) return
  map = L.map(el.value, { scrollWheelZoom: false })
  const tiles = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
  })
  tiles.on('tileerror', () => {
    status.value = '지도 배경을 불러오지 못했어요. 아래 링크로 확인해 주세요.'
  })
  tiles.addTo(map)
  layer = L.layerGroup().addTo(map)
  // 모바일 탭처럼 숨겨진 상태에서 만들어지면 크기가 0이므로, 보이게 될 때 다시 맞춘다
  resize = new ResizeObserver(() => {
    if (!map || !el.value?.clientWidth) return
    map.invalidateSize({ pan: false })
    if (bounds) map.fitBounds(bounds, { padding: [30, 30], maxZoom: 15 })
  })
  resize.observe(el.value)
}

function draw() {
  if (!located.value.length) {
    destroy()
    return
  }
  ensureMap()
  if (!map || !layer) return
  layer.clearLayers()
  const markers = located.value.map((s) =>
    L.marker([s.place!.lat!, s.place!.lng!], {
      title: `${s.no}. ${s.label}`,
      icon: L.divIcon({ className: 'itinerary-marker', html: `<span>${s.no}</span>`, iconSize: [30, 30], iconAnchor: [15, 15] }),
    })
      .bindPopup(`<strong>${s.no}. ${escapeHtml(s.label)}</strong>${s.time ? `<br>${hhmm(s.time)}` : ''}`)
      .addTo(layer!),
  )
  // 좌표를 모르는 지점을 건너뛰어 잇지 않는다 (다른 동선처럼 보이지 않게)
  const all = stops.value
  for (let i = 1; i < all.length; i++) {
    const a = all[i - 1].place
    const b = all[i].place
    if (known(a) && known(b)) {
      L.polyline(
        [
          [a.lat!, a.lng!],
          [b.lat!, b.lng!],
        ],
        { color: '#d62e50', weight: 3, dashArray: '7 9' },
      ).addTo(layer)
    }
  }
  bounds = L.featureGroup(markers).getBounds()
  if (el.value?.clientWidth) map.fitBounds(bounds, { padding: [30, 30], maxZoom: 15 })
  status.value = `확인된 장소 ${located.value.length}곳 · 마커를 누르면 이름과 시각이 보여요.`
}

function destroy() {
  resize?.disconnect()
  map?.remove()
  map = null
  layer = null
  resize = null
  bounds = null
}

watch(
  () => JSON.stringify(stops.value.map((s) => [s.label, s.time, s.place?.lat, s.place?.lng])),
  async () => {
    await nextTick()
    draw()
  },
  { immediate: true },
)
onBeforeUnmount(destroy)
</script>

<template>
  <section class="itinerary-map">
    <h3>일정 동선 지도</h3>
    <div v-show="located.length" ref="el" class="canvas" role="region" aria-label="방문 장소와 순서 지도" />
    <p v-if="!stops.length" class="muted note">후보를 고르면 방문 순서가 지도에 표시돼요.</p>
    <p v-else-if="!located.length" class="muted note">확인된 장소 좌표가 없어 아직 지도에 표시할 수 없어요.</p>
    <p v-else class="muted note" role="status">{{ status }}</p>
    <template v-if="stops.length">
      <p class="muted note">번호는 일정 순서예요. 점선은 방문 순서이며 실제 도로 경로가 아니에요.</p>
      <ol class="stop-list">
        <li v-for="s in stops" :key="s.no" :value="s.no">
          <strong>{{ s.no }}. {{ s.label }}</strong>
          <small v-if="!known(s.place)">좌표 미확인 · 지도 표시 제외</small>
          <a class="map-link" :href="naverLink(s)" target="_blank" rel="noopener noreferrer">네이버 지도에서 보기</a>
        </li>
      </ol>
    </template>
  </section>
</template>

<style scoped>
h3 {
  margin-bottom: 12px;
}

.canvas {
  height: 260px;
  border-radius: 14px;
  border: 1px solid var(--border);
  overflow: hidden;
  z-index: 0;
}

.note {
  font-size: 0.8rem;
  line-height: 1.6;
  margin: 8px 0 0;
}

.stop-list {
  margin: 12px 0 0;
  padding-left: 0;
  list-style: none;
  display: grid;
  gap: 8px;
  font-size: 0.85rem;
}

.stop-list li {
  display: grid;
  gap: 2px;
}

.stop-list .map-link {
  font-size: 0.8rem;
}

:global(.itinerary-marker span) {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: #d62e50;
  color: #fff;
  font-weight: 700;
  font-size: 0.85rem;
  border: 2px solid #fff;
  box-shadow: 0 2px 6px #0000003d;
}
</style>
