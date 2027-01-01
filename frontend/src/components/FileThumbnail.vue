<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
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
// 大图缩略图在后台生成期间服务端返回 503（X-Thumbnail-Status: pending），此时应显示骨架屏并自动重试
const MAX_PENDING_RETRIES = 25
const PENDING_RETRY_DELAY_MS = 1200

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

const loaded = ref(false)
const failed = ref(false)
const retryNonce = ref(0)
let retryCount = 0
let retryTimer = null
let retryController = null
let disposed = false

const src = computed(() => {
  if (!kind.value) return ''
  const version = `${props.entry.lastModified || ''}-${props.entry.size ?? ''}-${props.revision}`
  const root = props.root || props.entry.root || ''
  const url = adminApi.thumbnailUrl(root, props.entry.path, props.size, version)
  return retryNonce.value ? `${url}&_r=${retryNonce.value}` : url
})

const identity = computed(() => {
  const entry = props.entry || {}
  return `${props.root || entry.root || ''}|${entry.path || ''}|${entry.lastModified || ''}|${entry.size ?? ''}|${props.revision}`
})

function clearRetry() {
  if (retryTimer) {
    clearTimeout(retryTimer)
    retryTimer = null
  }
  if (retryController) {
    retryController.abort()
    retryController = null
  }
}

watch(identity, () => {
  clearRetry()
  retryCount = 0
  retryNonce.value = 0
  loaded.value = false
  failed.value = false
})

watch(src, () => {
  loaded.value = false
})

async function handleLoadError() {
  if (disposed || failed.value) return
  if (retryCount >= MAX_PENDING_RETRIES) {
    failed.value = true
    return
  }
  clearRetry()
  const controller = new AbortController()
  retryController = controller
  try {
    // <img> 的 error 事件不带状态码，用 HEAD 探测是“后台生成中(503)”还是真正失败
    const response = await fetch(src.value, {
      method: 'HEAD',
      credentials: 'same-origin',
      cache: 'no-store',
      signal: controller.signal
    })
    if (disposed || controller.signal.aborted) return
    if (response.status === 503) {
      retryCount += 1
      retryTimer = setTimeout(() => {
        if (disposed) return
        loaded.value = false
        retryNonce.value += 1
      }, PENDING_RETRY_DELAY_MS)
      return
    }
    if (response.ok) {
      // 后台已生成完成，加参数重新加载以绕过旧 URL 的失败状态
      retryCount += 1
      loaded.value = false
      retryNonce.value += 1
      return
    }
    failed.value = true
  } catch {
    if (controller.signal.aborted || disposed) return
    failed.value = true
  }
}

onBeforeUnmount(() => {
  disposed = true
  clearRetry()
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
      @error="handleLoadError"
    />
    <span v-if="kind && kind !== 'folder' && !failed && !loaded" class="thumb-skeleton" aria-hidden="true"></span>
    <span v-if="kind === 'video' && loaded" class="thumb-play" aria-hidden="true">
      <AppIcon name="play" :size="9" />
    </span>
  </span>
</template>
