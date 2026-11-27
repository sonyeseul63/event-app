<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'

import { lastSessionId } from '../lib/lastSession'

const route = useRoute()
const resume = computed(() => {
  const id = lastSessionId()
  return id && route.params.id !== id ? `/sessions/${id}` : null
})
</script>

<template>
  <header class="site-header">
    <RouterLink class="brand" to="/" aria-label="celebrate. 홈">
      <span class="brand-mark" aria-hidden="true">✳</span> celebrate<span>.</span>
    </RouterLink>
    <nav aria-label="주 메뉴">
      <RouterLink to="/" :class="{ active: route.path === '/' }">새로운 계획</RouterLink>
      <RouterLink v-if="route.params.id" :to="route.path" class="active">지금 계획</RouterLink>
    </nav>
    <RouterLink v-if="resume" class="resume-link" :to="resume">계속 계획하기</RouterLink>
    <span v-else class="resume-spacer" />
  </header>
</template>

<style scoped>
.site-header {
  height: 88px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: 0 4.2%;
  border-bottom: 1px solid var(--border);
  background: #fff;
}

.brand {
  text-decoration: none;
  font-weight: 800;
  font-size: 1.7rem;
  letter-spacing: -0.07em;
  white-space: nowrap;
}

.brand > span:last-child {
  color: var(--primary);
}

.brand-mark {
  color: var(--primary);
  font-size: 2.3rem;
  vertical-align: middle;
  margin-right: 5px;
}

nav {
  display: flex;
  gap: 32px;
}

nav a {
  text-decoration: none;
  color: var(--muted);
  font-size: 0.9rem;
  font-weight: 500;
  padding: 30px 0;
}

nav a.active {
  color: var(--text);
  border-bottom: 2px solid var(--primary);
}

.resume-link {
  font-size: 0.85rem;
  border: 1px solid var(--border);
  border-radius: 99px;
  padding: 12px 18px;
  text-decoration: none;
}

.resume-spacer {
  width: 120px;
}

@media (max-width: 767px) {
  .site-header {
    height: 74px;
    padding: 0 20px;
  }

  .brand {
    font-size: 1.45rem;
  }

  .brand-mark {
    font-size: 1.8rem;
  }

  nav {
    gap: 15px;
  }

  nav a {
    padding: 25px 0;
    font-size: 0.8rem;
  }

  .resume-link,
  .resume-spacer {
    display: none;
  }
}
</style>
