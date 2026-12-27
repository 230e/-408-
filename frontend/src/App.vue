<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppShell from './components/AppShell.vue'
import AdminShell from './components/AdminShell.vue'

const route = useRoute()
const isPublic = computed(() => Boolean(route.meta.public))
const isAdmin = computed(() => route.meta.shell === 'admin')
const isBare = computed(() => route.meta.shell === 'bare')
</script>

<template>
  <router-view v-if="isPublic || isBare" />
  <AdminShell v-else-if="isAdmin" />
  <AppShell v-else />
</template>
