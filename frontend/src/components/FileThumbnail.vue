<script setup>
import { computed, ref, watch } from 'vue'
import { adminApi } from '../api.js'
import AppIcon from './AppIcon.vue'

const props = defineProps({
  entry: { type: Object, required: true },
  root: { type: String, required: true },
  size: { type: Number, default: 160 },
  iconSize: { type: [Number, String], default: 22 },
  revision: { type: Number, default: 0 },
  folderEnabled: { type: Boolean, default: false }
})

const IMAGE_EXTENSIONS = new Set(['jpg', 'jpeg', 'png', 'gif', 'bmp', 'webp', 'avif'])
const VIDEO_EXTENSIONS = new Set([
  'mp4', 'm4v', 'mov', 'mkv', 'webm', '3gp', 'avi', 'flv', 'ts', 'mpg', 'mpeg', 'wmv'
])

const isFolder = computed(() => props.entry?.type === 'directory')

const kind = computed(() => {
  if (isFolder.value) {
    return props.folderEnabled && !props.entry?.isVirtualRootEntry ? 'folder' : ''
  }
  const name = props.entry?.name || ''
  const index = name.lastIndexOf('.')
  if (index < 0) return ''
  const extension = name.slice(index + 1).toLowerCase()
  if (IMAGE_EXTENSIONS.has(extension)) return 'image'
  if (VIDEO_EXTENSIONS.has(extension)) return 'video'
  return ''
})

const src = computed(() => {
  if (!kind.value) return ''
  const version = `${props.entry.lastModified || ''}-${props.entry.size ?? ''}-${props.revision}`
  const root = props.root || props.entry.root || ''
  return adminApi.thumbnailUrl(root, props.entry.path, props.size, version)
})

const loaded = ref(false)
const failed = ref(false)

watch(src, () => {
  loaded.value = false
  failed.value = false
})

const fallbackIcon = computed(() => {
  if (kind.value === 'folder' || isFolder.value) return 'folder'
  if (kind.value === 'video') return 'video'
  if (kind.value === 'image') return 'image'
  return 'file'
})
</script>

<template>
  <span class="thumb-frame" :class="kind || 'generic'">
    <AppIcon :name="fallbackIcon" :size="iconSize" />
    <img
      v-if="kind && !failed"
      :key="src"
      :src="src"
      class="thumb-img"
      :class="{ loaded }"
      loading="lazy"
      decoding="async"
      alt=""
      draggable="false"
      @load="loaded = true"
      @error="failed = true"
    />
    <span v-if="kind && kind !== 'folder' && !failed && !loaded" class="thumb-skeleton" aria-hidden="true"></span>
    <span v-if="kind === 'video' && loaded" class="thumb-play" aria-hidden="true">
      <AppIcon name="play" :size="9" />
    </span>
  </span>
</template>
