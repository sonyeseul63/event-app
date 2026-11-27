import { createPinia } from 'pinia'
import { createApp } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'

import App from './App.vue'
import HomePage from './pages/HomePage.vue'
import WorkspacePage from './pages/WorkspacePage.vue'
import './styles.css'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: HomePage },
    { path: '/sessions/:id', component: WorkspacePage, props: true },
  ],
})

createApp(App).use(createPinia()).use(router).mount('#app')
