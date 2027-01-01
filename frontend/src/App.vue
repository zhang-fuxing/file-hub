<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { adminApi, authApi, serverApi, setUnauthorizedHandler } from './api.js'
import AppIcon from './components/AppIcon.vue'
import FileThumbnail from './components/FileThumbnail.vue'
import appIconUrl from './assets/file-hub-icon.png'
import {
  uploadState,
  initializeUploads,
  addFiles,
  pauseTask,
  resumeTask,
  retryTask,
  overwriteTask,
  cancelTask,
  attachFileToTask,
  removeTask,
  clearCompleted,
  onFilesChanged
} from './uploadStore.js'

const PAGE_SIZE = 200
const ROW_HEIGHT = 64
const OVERSCAN = 6
const GRID_OVERSCAN_ROWS = 2
const VIEW_MODE_KEY = 'file-hub-view-mode'
const viewMode = ref(localStorage.getItem(VIEW_MODE_KEY) === 'grid' ? 'grid' : 'list')

const roots = ref([])
const currentRoot = ref('')
const currentPath = ref('')
const entries = ref([])
const total = ref(0)
const hasMore = ref(false)
const loadedPage = ref(0)
const folderThumbnailsEnabled = ref(false)
const loadingRoots = ref(true)
const loadingInitial = ref(false)
const loadingMore = ref(false)
const loadMoreError = ref('')
const errorMessage = ref('')
const dragging = ref(false)
const fileInput = ref(null)
const folderInput = ref(null)

const searchInput = ref('')
const scopeInput = ref('directory')
const fileTypeInput = ref('')
const sortInput = ref('name')
const orderInput = ref('asc')
const activeQuery = reactive({
  keyword: '',
  scope: 'directory',
  sort: 'name',
  order: 'asc',
  fileType: ''
})

const FILE_TYPE_LABELS = {
  directory: '文件夹',
  image: '图片',
  video: '视频',
  audio: '音频',
  document: '文档',
  archive: '压缩包',
  other: '其他'
}
const FILE_TYPE_OPTIONS = [
  { value: '', label: '全部类型' },
  { value: 'directory', label: '文件夹' },
  { value: 'image', label: '图片' },
  { value: 'video', label: '视频' },
  { value: 'audio', label: '音频' },
  { value: 'document', label: '文档' },
  { value: 'archive', label: '压缩包' },
  { value: 'other', label: '其他' }
]

const scrollContainer = ref(null)
const listHead = ref(null)
const scrollTop = ref(0)
const viewportHeight = ref(600)
const viewportWidth = ref(800)
const headerHeight = ref(42)
const scrollPositions = new Map()
const MAX_SCROLL_POSITIONS = 100
let restoringScroll = false
let displayedScrollKey = '__none__'

function directoryScrollKey() {
  if (!currentRoot.value || activeQuery.keyword || activeQuery.scope !== 'directory' || activeQuery.fileType) return ''
  return `${viewMode.value}|${activeQuery.sort}|${activeQuery.order}|${currentRoot.value}:${currentPath.value}`
}

function rememberCurrentScroll() {
  const key = directoryScrollKey()
  const container = scrollContainer.value
  if (!key || !container || displayedScrollKey !== key) return
  scrollPositions.set(key, container.scrollTop)
  if (scrollPositions.size > MAX_SCROLL_POSITIONS) {
    scrollPositions.delete(scrollPositions.keys().next().value)
  }
}

const newFolderModal = ref(false)
const newFolderName = ref('')
const newFolderError = ref('')
const creatingFolder = ref(false)

const pendingDelete = ref(null)
const deleting = ref(false)
const deleteRecursive = ref(false)
const deleteError = ref('')

const selectMode = ref(false)
const selectedKeys = ref(new Set())
const pendingBatchDelete = ref(false)
const batchDeleteRecursive = ref(false)
const batchDeleting = ref(false)

const VIDEO_EXTENSIONS = new Set([
  'mp4', 'm4v', 'mov', 'mkv', 'webm', '3gp', 'avi', 'flv', 'ts', 'mpg', 'mpeg', 'wmv'
])
const thumbnailRevisions = reactive({})
const coverDialog = reactive({
  visible: false,
  token: 0,
  root: '',
  path: '',
  name: '',
  sourceVersion: '',
  timeInput: '',
  loadingMeta: false,
  refreshing: false,
  previewFailed: false,
  error: '',
  info: null
})

const rootManageModal = ref(false)
const managedRoots = ref([])
const rootOptions = reactive({
  dynamicEnabled: false,
  dynamicRootsFile: ''
})
const loadingRootManagement = ref(false)
const rootManagementError = ref('')
const rootFormVisible = ref(false)
const editingRootName = ref('')
const rootForm = reactive({
  name: '',
  path: '',
  missingPolicy: 'fail'
})
const savingRoot = ref(false)
const rootFormError = ref('')
const rootNameInput = ref(null)
const rootPathInput = ref(null)
const pendingRootDelete = ref(null)
const deletingRoot = ref(false)
const rootDeleteError = ref('')
let rootManageToken = 0

const authState = reactive({
  loading: true,
  enabled: false,
  authenticated: false,
  user: null
})
const serverInfo = reactive({
  name: 'FileHub',
  version: '',
  buildTime: '',
  gitCommit: ''
})
const serverVersionText = computed(() => (serverInfo.version ? `服务端 v${serverInfo.version}` : '服务端版本未提供'))
const serverVersionTitle = computed(() => {
  const details = []
  if (serverInfo.buildTime) details.push(`构建时间：${serverInfo.buildTime}`)
  if (serverInfo.gitCommit) details.push(`提交：${serverInfo.gitCommit}`)
  return details.length ? `${serverVersionText.value} · ${details.join(' · ')}` : serverVersionText.value
})
const loginForm = reactive({
  username: '',
  password: '',
  error: '',
  submitting: false
})
const userManageModal = ref(false)
const users = ref([])
const userManageRoots = ref([])
const loadingUsers = ref(false)
const userManageError = ref('')
const userFormVisible = ref(false)
const creatingUser = ref(false)
const userFormError = ref('')
const userForm = reactive({
  username: '',
  displayName: '',
  password: '',
  role: 'USER'
})
const permissionEditor = reactive({
  visible: false,
  userId: null,
  username: '',
  saving: false,
  error: '',
  values: {},
  pathRules: []
})
const passwordEditor = reactive({
  visible: false,
  userId: null,
  username: '',
  password: '',
  saving: false,
  error: ''
})
const keyManageModal = ref(false)
const loginKeys = ref([])
const loadingKeys = ref(false)
const keyManageError = ref('')
const deletingKeyId = ref(null)
const clearingKeysUserId = ref(null)
let uploadsInitialized = false

const isAdmin = computed(() => !authState.enabled || authState.user?.role === 'ADMIN')

const settingsMenuOpen = ref(false)
const settingsMenuRef = ref(null)
const settingsMenuButton = ref(null)

const toast = reactive({ visible: false, message: '', type: 'info' })
let toastTimer = null
let unsubscribeFiles = null
let activeController = null
let browseToken = 0
let resizeObserver = null

const rootLabel = computed(() => {
  const found = roots.value.find((root) => root.name === currentRoot.value)
  return found ? found.name : (currentRoot.value || '共享目录')
})

const pathSegments = computed(() => (currentPath.value ? currentPath.value.split('/').filter(Boolean) : []))

const breadcrumbs = computed(() => {
  const crumbs = [{ label: '/', root: '', path: '', key: 'root:/' }]
  if (!currentRoot.value) return crumbs
  crumbs.push({ label: rootLabel.value, root: currentRoot.value, path: '', key: `root:${currentRoot.value}` })
  pathSegments.value.forEach((segment, index) => {
    crumbs.push({
      label: segment,
      root: currentRoot.value,
      path: pathSegments.value.slice(0, index + 1).join('/'),
      key: `path:${currentRoot.value}:${index}`
    })
  })
  return crumbs
})

const isSearchMode = computed(() => Boolean(activeQuery.keyword) || (Boolean(currentRoot.value) && activeQuery.scope !== 'directory'))
const hasTypeFilter = computed(() => Boolean(activeQuery.fileType))
const isFilteredView = computed(() => isSearchMode.value || hasTypeFilter.value)

const resultSummaryText = computed(() => {
  const keywordLabel = activeQuery.keyword ? `“${activeQuery.keyword}”` : '全部条目'
  const typeLabel = activeQuery.fileType ? ` · 类型：${FILE_TYPE_LABELS[activeQuery.fileType] || activeQuery.fileType}` : ''
  if (activeQuery.scope === 'all') {
    return `所有共享目录及子目录 · ${keywordLabel}${typeLabel} · 共 ${total.value} 项`
  }
  if (activeQuery.scope === 'subtree') {
    return `当前目录及子目录 · ${keywordLabel}${typeLabel} · 共 ${total.value} 项`
  }
  return `当前目录 · ${keywordLabel}${typeLabel} · 共 ${total.value} 项`
})

const activeTaskCount = computed(() => uploadState.tasks.filter((task) => task.status !== 'done').length)
const doneTaskCount = computed(() => uploadState.tasks.filter((task) => task.status === 'done').length)

function rootInfo(rootName) {
  return roots.value.find((root) => root.name === rootName)
}

function canRoot(rootName, permission) {
  if (!authState.enabled) return true
  const root = rootInfo(rootName)
  if (!root) return false
  const permissions = Array.isArray(root.permissions) ? root.permissions : []
  return permissions.includes(permission)
}

function canWriteCurrentRoot() {
  return Boolean(currentRoot.value) && canRoot(currentRoot.value, 'WRITE')
}

function canDeleteEntry(entry) {
  return canRoot(entryRoot(entry), 'DELETE')
}

function entryKey(entry) {
  return `${entryRoot(entry)}\u0000${entry.path || ''}`
}

function canSelectEntry(entry) {
  return Boolean(entry) && !entry.isVirtualRootEntry && canDeleteEntry(entry)
}

const selectableEntries = computed(() => entries.value.filter((entry) => canSelectEntry(entry)))

const selectedEntries = computed(() => entries.value.filter(
  (entry) => canSelectEntry(entry) && selectedKeys.value.has(entryKey(entry))
))

const allSelectableSelected = computed(() => selectableEntries.value.length > 0
  && selectableEntries.value.every((entry) => selectedKeys.value.has(entryKey(entry))))

const someSelectableSelected = computed(() => !allSelectableSelected.value && selectedEntries.value.length > 0)

const batchDeleteHasDirectory = computed(() => selectedEntries.value.some((entry) => entry.type === 'directory'))

function isSelected(entry) {
  return selectedKeys.value.has(entryKey(entry))
}

function clearSelection() {
  selectedKeys.value = new Set()
  selectMode.value = false
}

function pruneSelection() {
  const available = new Set(selectableEntries.value.map(entryKey))
  const next = new Set([...selectedKeys.value].filter((key) => available.has(key)))
  selectedKeys.value = next
  if (selectMode.value && !selectableEntries.value.length) {
    selectMode.value = false
  }
}

function toggleSelectMode() {
  if (selectMode.value) {
    clearSelection()
    return
  }
  if (!selectableEntries.value.length) {
    showToast('当前列表没有可删除的项目，或缺少删除权限', 'error')
    return
  }
  selectMode.value = true
}

function toggleSelect(entry) {
  if (!canSelectEntry(entry)) return
  const key = entryKey(entry)
  const next = new Set(selectedKeys.value)
  if (next.has(key)) {
    next.delete(key)
  } else {
    next.add(key)
  }
  selectedKeys.value = next
}

function toggleSelectAll() {
  if (allSelectableSelected.value) {
    selectedKeys.value = new Set()
    return
  }
  selectedKeys.value = new Set(selectableEntries.value.map(entryKey))
}

function handleEntryClick(entry) {
  if (selectMode.value) {
    toggleSelect(entry)
    return
  }
  openEntry(entry)
}

function canManageCurrentRoot() {
  return Boolean(currentRoot.value) && canRoot(currentRoot.value, 'WRITE')
}

const currentRootReadOnly = computed(() => Boolean(currentRoot.value) && !canWriteCurrentRoot())

const virtualHeight = computed(() => entries.value.length * ROW_HEIGHT)

const visibleRows = computed(() => {
  const count = entries.value.length
  if (!count || viewMode.value !== 'list') return []
  const startIndex = Math.max(
    0,
    Math.floor(Math.max(0, scrollTop.value - headerHeight.value) / ROW_HEIGHT) - OVERSCAN
  )
  const windowSize = Math.ceil((viewportHeight.value || 600) / ROW_HEIGHT) + OVERSCAN * 2
  const endIndex = Math.min(count, startIndex + windowSize)
  const rows = []
  for (let index = startIndex; index < endIndex; index++) {
    const entry = entries.value[index]
    rows.push({
      entry,
      index,
      key: `${entry.root || ''}:${entry.path || entry.name}:${index}`,
      style: { transform: `translateY(${index * ROW_HEIGHT}px)` }
    })
  }
  return rows
})

const gridLayout = computed(() => {
  const width = Math.max(280, viewportWidth.value || 800)
  const compact = width <= 640
  const tablet = width <= 900
  const gap = compact ? 10 : 14
  const paddingX = compact ? 10 : 16
  const paddingTop = compact ? 10 : 14
  const paddingBottom = compact ? 16 : 20
  const minCardWidth = compact ? 132 : tablet ? 144 : 164
  const availableWidth = Math.max(minCardWidth, width - paddingX * 2)
  const columns = Math.max(1, Math.floor((availableWidth + gap) / (minCardWidth + gap)))
  const cardWidth = Math.floor((availableWidth - gap * (columns - 1)) / columns)
  const previewHeight = Math.max(84, Math.round(cardWidth * 0.72))
  const cardHeight = previewHeight + 74
  const rowHeight = cardHeight + gap
  const totalRows = entries.value.length ? Math.ceil(entries.value.length / columns) : 0
  const contentHeight = totalRows ? paddingTop + totalRows * rowHeight - gap + paddingBottom : 0
  return {
    columns,
    gap,
    paddingX,
    paddingTop,
    paddingBottom,
    cardWidth,
    previewHeight,
    cardHeight,
    rowHeight,
    totalRows,
    contentHeight
  }
})

const visibleCards = computed(() => {
  if (viewMode.value !== 'grid') return []
  const count = entries.value.length
  if (!count) return []
  const layout = gridLayout.value
  const firstRow = Math.max(
    0,
    Math.floor(Math.max(0, scrollTop.value - layout.paddingTop) / layout.rowHeight) - GRID_OVERSCAN_ROWS
  )
  const visibleRowCount = Math.ceil((viewportHeight.value || 600) / layout.rowHeight) + GRID_OVERSCAN_ROWS * 2
  const lastRow = Math.min(layout.totalRows, firstRow + visibleRowCount)
  const startIndex = firstRow * layout.columns
  const endIndex = Math.min(count, lastRow * layout.columns)
  const cards = []
  for (let index = startIndex; index < endIndex; index++) {
    const entry = entries.value[index]
    const row = Math.floor(index / layout.columns)
    const column = index % layout.columns
    const x = layout.paddingX + column * (layout.cardWidth + layout.gap)
    const y = layout.paddingTop + row * layout.rowHeight
    cards.push({
      entry,
      index,
      key: `${entry.root || ''}:${entry.path || entry.name}:${index}`,
      style: {
        transform: `translate3d(${x}px, ${y}px, 0)`,
        width: `${layout.cardWidth}px`,
        height: `${layout.cardHeight}px`
      }
    })
  }
  return cards
})

const statusLabels = {
  waiting: '排队中',
  uploading: '上传中',
  paused: '已暂停',
  'needs-file': '待续传',
  error: '上传失败',
  finalizing: '正在完成',
  done: '已完成'
}

const missingPolicyLabels = {
  fail: '阻止启动（fail）',
  create: '不存在时自动创建（create）',
  ignore: '忽略缺失目录（ignore）'
}

function missingPolicyLabel(value) {
  return missingPolicyLabels[value] || value || '—'
}

function showToast(message, type = 'info') {
  toast.message = message
  toast.type = type
  toast.visible = true
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.visible = false
  }, 3200)
}

function formatBytes(bytes) {
  if (bytes == null || Number.isNaN(Number(bytes))) return '—'
  const value = Number(bytes)
  if (value === 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  const exponent = Math.min(Math.floor(Math.log(value) / Math.log(1024)), units.length - 1)
  const amount = value / 1024 ** exponent
  const digits = exponent === 0 ? 0 : amount >= 100 ? 0 : amount >= 10 ? 1 : 2
  return `${amount.toFixed(digits)} ${units[exponent]}`
}

function formatTime(iso) {
  if (!iso) return '—'
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return '—'
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

function joinPath(base, name) {
  return [base, name].filter(Boolean).join('/')
}

function entryRoot(entry) {
  return entry.root || currentRoot.value
}

function entryLocation(entry) {
  return `${entryRoot(entry)}:/${entry.path}`
}

function isVideoEntry(entry) {
  if (!entry || entry.type !== 'file') return false
  const name = entry.name || ''
  const index = name.lastIndexOf('.')
  if (index < 0) return false
  return VIDEO_EXTENSIONS.has(name.slice(index + 1).toLowerCase())
}

function entryFileTypeKey(entry) {
  if (!entry) return 'other'
  if (entry.type === 'directory') return 'directory'
  return entry.fileType || 'other'
}

function fileTypeLabel(entry) {
  if (!entry) return '—'
  if (entry.type === 'directory') return '文件夹'
  const label = FILE_TYPE_LABELS[entryFileTypeKey(entry)] || '其他'
  const extension = String(entry.extension || '').toUpperCase()
  return extension ? `${extension} ${label}` : label
}

function thumbnailKey(root, path) {
  return `${root || ''}\u0000${path || ''}`
}

function thumbnailRevision(entry) {
  return thumbnailRevisions[thumbnailKey(entryRoot(entry), entry?.path)] || 0
}

const coverPreviewSrc = computed(() => {
  if (!coverDialog.visible || !coverDialog.root || !coverDialog.path) return ''
  const revision = thumbnailRevisions[thumbnailKey(coverDialog.root, coverDialog.path)] || 0
  const version = `cover-${coverDialog.sourceVersion}-${revision}`
  return adminApi.thumbnailUrl(coverDialog.root, coverDialog.path, 480, version)
})

const coverStatusText = computed(() => {
  if (coverDialog.loadingMeta) return '正在读取封面信息…'
  const info = coverDialog.info
  if (!info) return ''
  if (info.status === 'MISSING') return '尚未生成封面'
  if (info.status !== 'READY') return '当前封面生成失败，可以重新抽帧或指定抽帧时间'
  const size = info.width && info.height ? ` · ${info.width}×${info.height}` : ''
  if (info.customTime && info.frameTimeSeconds != null) {
    return `当前封面：手动抽帧 · ${formatFrameSeconds(info.frameTimeSeconds)} 秒${size}`
  }
  if (info.frameTimeSeconds != null) {
    return `当前封面：自动抽帧 · 实际约 ${formatFrameSeconds(info.frameTimeSeconds)} 秒处${size}`
  }
  return `当前封面：自动抽帧${size}`
})

watch(coverPreviewSrc, () => {
  coverDialog.previewFailed = false
})

function formatFrameSeconds(seconds) {
  const value = Number(seconds)
  if (!Number.isFinite(value)) return ''
  return String(Number(value.toFixed(3)))
}

async function openCoverDialog(entry) {
  if (!isVideoEntry(entry)) return
  coverDialog.token++
  const token = coverDialog.token
  coverDialog.visible = true
  coverDialog.root = entryRoot(entry)
  coverDialog.path = entry.path
  coverDialog.name = entry.name
  coverDialog.sourceVersion = `${entry.lastModified || ''}-${entry.size ?? ''}`
  coverDialog.timeInput = ''
  coverDialog.loadingMeta = true
  coverDialog.refreshing = false
  coverDialog.previewFailed = false
  coverDialog.error = ''
  coverDialog.info = null
  try {
    const info = await adminApi.thumbnailMeta(coverDialog.root, coverDialog.path)
    if (token !== coverDialog.token) return
    coverDialog.info = info
    if (info?.customTime && info.frameTimeSeconds != null) {
      coverDialog.timeInput = formatFrameSeconds(info.frameTimeSeconds)
    }
  } catch (error) {
    if (token !== coverDialog.token) return
    coverDialog.error = error.message || '读取封面信息失败'
  } finally {
    if (token === coverDialog.token) {
      coverDialog.loadingMeta = false
    }
  }
}

function closeCoverDialog() {
  if (coverDialog.refreshing) return
  coverDialog.token++
  coverDialog.visible = false
}

async function refreshCover(forceAuto = false) {
  if (coverDialog.refreshing || coverDialog.loadingMeta) return
  let timeSeconds = null
  if (!forceAuto) {
    const raw = String(coverDialog.timeInput ?? '').trim()
    if (raw) {
      const parsed = Number(raw)
      if (!Number.isFinite(parsed) || parsed < 0) {
        coverDialog.error = '抽帧时间请输入不小于 0 的秒数，留空表示自动抽帧'
        return
      }
      if (parsed > 2592000) {
        coverDialog.error = '抽帧时间不能超过 2592000 秒（30 天）'
        return
      }
      timeSeconds = parsed
    }
  }
  coverDialog.refreshing = true
  coverDialog.error = ''
  try {
    const result = await adminApi.refreshThumbnail({
      root: coverDialog.root,
      path: coverDialog.path,
      timeSeconds
    })
    coverDialog.info = result
    if (forceAuto) {
      coverDialog.timeInput = ''
    }
    const key = thumbnailKey(coverDialog.root, coverDialog.path)
    thumbnailRevisions[key] = (thumbnailRevisions[key] || 0) + 1
    coverDialog.previewFailed = false
    if (timeSeconds == null) {
      showToast('已恢复自动抽帧并更新封面', 'success')
    } else {
      const actual = result.frameTimeSeconds != null ? result.frameTimeSeconds : timeSeconds
      showToast(`已在 ${formatFrameSeconds(actual)} 秒处更新封面`, 'success')
    }
  } catch (error) {
    coverDialog.error = error.message || '重新抽帧失败，请尝试其他时间'
  } finally {
    coverDialog.refreshing = false
  }
}

function mobileEntryMeta(entry) {
  if (entry.isVirtualRootEntry) {
    const kind = entry.rootSource === 'dynamic' ? '动态共享目录' : '共享目录'
    return `${kind} · 点击进入`
  }
  const isDirectory = entry.type === 'directory'
  const typeLabel = fileTypeLabel(entry)
  if (isSearchMode.value) {
    const location = entryLocation(entry)
    return isDirectory
      ? `${location} · ${typeLabel}`
      : `${location} · ${typeLabel} · ${formatBytes(entry.size)}`
  }
  return isDirectory
    ? `${typeLabel} · ${formatTime(entry.lastModified)}`
    : `${typeLabel} · ${formatBytes(entry.size)} · ${formatTime(entry.lastModified)}`
}

function browseParams(page) {
  const atVirtualRoot = !currentRoot.value
  return {
    root: atVirtualRoot ? '' : currentRoot.value,
    path: atVirtualRoot ? '' : currentPath.value,
    keyword: activeQuery.keyword,
    scope: atVirtualRoot ? 'all' : activeQuery.scope,
    sort: activeQuery.sort,
    order: activeQuery.order,
    fileType: atVirtualRoot ? '' : activeQuery.fileType,
    page,
    size: PAGE_SIZE
  }
}

function buildVirtualRootEntries() {
  const direction = activeQuery.order === 'desc' ? -1 : 1
  return [...roots.value]
    .sort((left, right) => left.name.localeCompare(right.name, 'zh-CN', { numeric: true, sensitivity: 'base' }) * direction)
    .map((root) => ({
      root: root.name,
      name: root.name,
      path: '',
      type: 'directory',
      size: 0,
      lastModified: null,
      fileType: 'directory',
      extension: '',
      isVirtualRootEntry: true,
      rootSource: root.source || 'static'
    }))
}

function updateViewport() {
  const container = scrollContainer.value
  if (container) {
    viewportHeight.value = container.clientHeight || window.innerHeight
    viewportWidth.value = container.clientWidth || window.innerWidth
    scrollTop.value = container.scrollTop
  } else {
    viewportHeight.value = window.innerHeight
    viewportWidth.value = window.innerWidth
  }
  const head = listHead.value
  headerHeight.value = head && head.offsetParent !== null ? head.offsetHeight : 0
}

function loadMoreThreshold() {
  return viewMode.value === 'grid' ? gridLayout.value.rowHeight * 2 : ROW_HEIGHT * 8
}

function onScroll(event) {
  const container = event.target
  scrollTop.value = container.scrollTop
  viewportHeight.value = container.clientHeight
  if (!restoringScroll && !loadingInitial.value) rememberCurrentScroll()
  if (hasMore.value && !loadingInitial.value && !loadingMore.value && !loadMoreError.value) {
    const distanceToBottom = container.scrollHeight - container.scrollTop - container.clientHeight
    if (distanceToBottom < loadMoreThreshold()) {
      loadMore()
    }
  }
}

function maybeLoadMore() {
  if (!hasMore.value || loadingInitial.value || loadingMore.value || loadMoreError.value) return
  const container = scrollContainer.value
  if (!container) return
  if (container.scrollHeight <= container.scrollTop + container.clientHeight + loadMoreThreshold() * 0.4) {
    loadMore()
  }
}

function currentFirstVisibleIndex() {
  const offset = Math.max(0, scrollTop.value - headerHeight.value)
  if (viewMode.value === 'grid') {
    const layout = gridLayout.value
    return Math.floor(offset / layout.rowHeight) * layout.columns
  }
  return Math.floor(offset / ROW_HEIGHT)
}

async function setViewMode(mode) {
  if (mode !== 'list' && mode !== 'grid') return
  if (viewMode.value === mode) return
  const anchorIndex = currentFirstVisibleIndex()
  viewMode.value = mode
  localStorage.setItem(VIEW_MODE_KEY, mode)
  await nextTick()
  updateViewport()
  const container = scrollContainer.value
  if (!container) return
  let targetTop = 0
  if (anchorIndex > 0) {
    if (mode === 'grid') {
      const layout = gridLayout.value
      const row = Math.floor(anchorIndex / layout.columns)
      targetTop = layout.paddingTop + row * layout.rowHeight
    } else {
      targetTop = headerHeight.value + anchorIndex * ROW_HEIGHT
    }
  }
  container.scrollTop = targetTop
  scrollTop.value = container.scrollTop
}

async function reloadEntries() {
  if (!loadingInitial.value) rememberCurrentScroll()
  const targetKey = directoryScrollKey()
  const targetTop = targetKey ? (scrollPositions.get(targetKey) || 0) : 0
  if (!roots.value.length) {
    if (activeController) activeController.abort()
    browseToken++
    entries.value = []
    total.value = 0
    hasMore.value = false
    loadingInitial.value = false
    loadingMore.value = false
    loadMoreError.value = ''
    return
  }
  if (!currentRoot.value && !activeQuery.keyword) {
    if (activeController) activeController.abort()
    browseToken++
    entries.value = buildVirtualRootEntries()
    total.value = entries.value.length
    hasMore.value = false
    loadingInitial.value = false
    loadingMore.value = false
    loadedPage.value = 0
    loadMoreError.value = ''
    errorMessage.value = ''
    clearSelection()
    scrollTop.value = 0
    displayedScrollKey = '__none__'
    await nextTick()
    if (scrollContainer.value) scrollContainer.value.scrollTop = 0
    updateViewport()
    return
  }
  if (!currentRoot.value && activeQuery.scope !== 'all') {
    displayedScrollKey = '__none__'
    entries.value = []
    total.value = 0
    hasMore.value = false
    loadingInitial.value = false
    return
  }
  if (activeController) activeController.abort()
  activeController = new AbortController()
  const token = ++browseToken
  loadingInitial.value = true
  loadingMore.value = false
  loadMoreError.value = ''
  errorMessage.value = ''
  entries.value = []
  total.value = 0
  hasMore.value = false
  loadedPage.value = 0
  scrollTop.value = 0
  displayedScrollKey = targetKey || '__none__'
  await nextTick()
  if (scrollContainer.value) scrollContainer.value.scrollTop = 0
  updateViewport()
  try {
    const data = await adminApi.browse(browseParams(0), { signal: activeController.signal })
    if (token !== browseToken) return
    entries.value = Array.isArray(data.entries) ? data.entries : []
    folderThumbnailsEnabled.value = Boolean(data.folderThumbnailsEnabled)
    const parsedTotal = Number(data.total)
    total.value = Number.isFinite(parsedTotal) ? parsedTotal : entries.value.length
    hasMore.value = Boolean(data.hasMore)
    if (activeQuery.scope !== 'all' && typeof data.path === 'string') {
      currentPath.value = data.path
    }
    pruneSelection()
  } catch (error) {
    if (error?.name === 'AbortError' || token !== browseToken) return
    errorMessage.value = error.message || '加载失败'
  } finally {
    if (token === browseToken) {
      loadingInitial.value = false
      await nextTick()
      updateViewport()
      if (targetTop > 0) {
        await restoreScrollPosition(token, targetTop)
      } else {
        maybeLoadMore()
      }
    }
  }
}

async function restoreScrollPosition(token, targetTop) {
  if (!directoryScrollKey()) return
  restoringScroll = true
  try {
    for (let attempt = 0; attempt < 60 && token === browseToken; attempt++) {
      const container = scrollContainer.value
      if (!container) break
      await nextTick()
      updateViewport()
      const maxScroll = Math.max(0, container.scrollHeight - container.clientHeight)
      if (maxScroll >= targetTop || !hasMore.value) {
        container.scrollTop = Math.min(targetTop, maxScroll)
        scrollTop.value = container.scrollTop
        break
      }
      if (loadingMore.value) {
        await new Promise((resolve) => setTimeout(resolve, 60))
        continue
      }
      if (loadMoreError.value) break
      await loadMore()
    }
  } finally {
    restoringScroll = false
    const container = scrollContainer.value
    if (container) {
      scrollTop.value = container.scrollTop
      updateViewport()
      maybeLoadMore()
    }
  }
}

async function loadMore() {
  if (loadingInitial.value || loadingMore.value || !hasMore.value || loadMoreError.value) return
  if (!currentRoot.value && !activeQuery.keyword) return
  const token = browseToken
  const nextPage = loadedPage.value + 1
  loadingMore.value = true
  loadMoreError.value = ''
  let succeeded = false
  try {
    const data = await adminApi.browse(browseParams(nextPage), activeController ? { signal: activeController.signal } : {})
    if (token !== browseToken) return
    const incoming = Array.isArray(data.entries) ? data.entries : []
    entries.value.push(...incoming)
    folderThumbnailsEnabled.value = Boolean(data.folderThumbnailsEnabled)
    const parsedTotal = Number(data.total)
    if (Number.isFinite(parsedTotal)) total.value = parsedTotal
    hasMore.value = Boolean(data.hasMore)
    loadedPage.value = nextPage
    succeeded = true
  } catch (error) {
    if (error?.name === 'AbortError' || token !== browseToken) return
    loadMoreError.value = error.message || '加载更多失败'
  } finally {
    if (token === browseToken) {
      loadingMore.value = false
      if (succeeded) {
        await nextTick()
        updateViewport()
        maybeLoadMore()
      }
    }
  }
}

function retryLoadMore() {
  loadMoreError.value = ''
  loadMore()
}

function ensureUploadsInitialized() {
  if (uploadsInitialized) return
  uploadsInitialized = true
  initializeUploads()
}

function resetWorkspaceState() {
  if (activeController) activeController.abort()
  browseToken++
  scrollPositions.clear()
  displayedScrollKey = '__none__'
  roots.value = []
  currentRoot.value = ''
  currentPath.value = ''
  entries.value = []
  total.value = 0
  hasMore.value = false
  searchInput.value = ''
  activeQuery.keyword = ''
  activeQuery.scope = 'all'
  activeQuery.fileType = ''
  scopeInput.value = 'all'
  fileTypeInput.value = ''
  errorMessage.value = ''
  loadMoreError.value = ''
  loadingInitial.value = false
  loadingMore.value = false
  rootManageModal.value = false
  userManageModal.value = false
  newFolderModal.value = false
  pendingDelete.value = null
  pendingBatchDelete.value = false
  clearSelection()
  coverDialog.visible = false
}

function applyServerInfo(info) {
  if (!info || typeof info !== 'object') return
  serverInfo.name = info.name || 'FileHub'
  serverInfo.version = typeof info.version === 'string' ? info.version : ''
  serverInfo.buildTime = typeof info.buildTime === 'string' ? info.buildTime : ''
  serverInfo.gitCommit = typeof info.gitCommit === 'string' ? info.gitCommit : ''
}

async function refreshServerInfo() {
  try {
    applyServerInfo(await serverApi.info())
  } catch {
    // 旧版服务端没有版本接口时保持“未提供”，不阻断登录与文件浏览
  }
}

async function afterAuthenticated() {
  if (!serverInfo.version) {
    await refreshServerInfo()
  }
  ensureUploadsInitialized()
  await loadRoots()
}

async function bootstrapAuth() {
  authState.loading = true
  const [statusResult, infoResult] = await Promise.allSettled([authApi.status(), serverApi.info()])
  if (infoResult.status === 'fulfilled') {
    applyServerInfo(infoResult.value)
  }
  if (statusResult.status === 'fulfilled') {
    const status = statusResult.value
    authState.enabled = Boolean(status?.enabled)
    authState.authenticated = Boolean(status?.authenticated)
    authState.user = status?.user || null
  } else {
    // 兼容旧版服务端没有认证接口的情况，按无认证处理
    authState.enabled = false
    authState.authenticated = false
    authState.user = null
  }
  authState.loading = false
  if (authState.enabled && !authState.authenticated) {
    loadingRoots.value = false
    return
  }
  await afterAuthenticated()
}

async function submitLogin() {
  if (loginForm.submitting) return
  const username = loginForm.username.trim()
  const password = loginForm.password
  if (!username || !password) {
    loginForm.error = '请输入用户名和密码'
    return
  }
  loginForm.submitting = true
  loginForm.error = ''
  try {
    const result = await authApi.login(username, password)
    authState.enabled = true
    authState.authenticated = true
    authState.user = result?.user || null
    loginForm.password = ''
    loginForm.error = ''
    await afterAuthenticated()
  } catch (error) {
    loginForm.error = error.message || '登录失败'
  } finally {
    loginForm.submitting = false
  }
}

async function logout() {
  closeSettingsMenu()
  try {
    await authApi.logout()
  } catch {
    // 会话可能已失效，仍清理前端状态
  }
  authState.authenticated = false
  authState.user = null
  keyManageModal.value = false
  loginKeys.value = []
  keyManageError.value = ''
  loginForm.username = ''
  loginForm.password = ''
  loginForm.error = ''
  resetWorkspaceState()
  loadingRoots.value = false
}

function handleUnauthorized() {
  if (!authState.enabled) return
  if (!authState.authenticated) return
  closeSettingsMenu()
  authState.authenticated = false
  authState.user = null
  keyManageModal.value = false
  loginKeys.value = []
  loginForm.error = '登录已失效，请重新登录'
  resetWorkspaceState()
  loadingRoots.value = false
}

function formatFingerprint(fingerprint) {
  const value = String(fingerprint || '').toLowerCase()
  return value.match(/.{1,4}/g)?.join(':') || value
}

async function openKeyManage() {
  keyManageModal.value = true
  keyManageError.value = ''
  await loadLoginKeys()
}

async function loadLoginKeys() {
  loadingKeys.value = true
  keyManageError.value = ''
  try {
    const list = await authApi.keys()
    loginKeys.value = Array.isArray(list) ? list : []
  } catch (error) {
    keyManageError.value = error.message || '加载登录密钥失败'
  } finally {
    loadingKeys.value = false
  }
}

function closeKeyManage() {
  if (deletingKeyId.value) return
  keyManageModal.value = false
  loginKeys.value = []
  keyManageError.value = ''
}

async function removeLoginKey(key) {
  if (deletingKeyId.value) return
  if (!window.confirm(`确认移除登录密钥「${key.name}」？\n移除后该设备将无法再用此密钥登录，通过该密钥登录的会话会立即失效。`)) return
  deletingKeyId.value = key.id
  keyManageError.value = ''
  try {
    await authApi.deleteKey(key.id)
    showToast(`已移除登录密钥：${key.name}`, 'success')
    await loadLoginKeys()
  } catch (error) {
    keyManageError.value = error.message || '移除登录密钥失败'
  } finally {
    deletingKeyId.value = null
  }
}

async function clearUserKeys(user) {
  if (clearingKeysUserId.value) return
  if (!window.confirm(`确认清除用户「${user.username}」的所有登录密钥？\n清除后该用户通过密钥登录的会话会立即失效，仍可使用密码登录。`)) return
  clearingKeysUserId.value = user.id
  try {
    await adminApi.clearUserKeys(user.id)
    showToast(`已清除用户登录密钥：${user.username}`, 'success')
  } catch (error) {
    showToast(error.message || '清除登录密钥失败', 'error')
  } finally {
    clearingKeysUserId.value = null
  }
}

async function loadUsersAndRoots() {
  loadingUsers.value = true
  userManageError.value = ''
  try {
    const [userList, rootList] = await Promise.all([adminApi.users(), adminApi.roots()])
    users.value = Array.isArray(userList) ? userList : []
    userManageRoots.value = Array.isArray(rootList) ? rootList : []
  } catch (error) {
    userManageError.value = error.message || '加载用户列表失败'
  } finally {
    loadingUsers.value = false
  }
}

function openUserManage() {
  if (!isAdmin.value) return
  userManageModal.value = true
  userFormVisible.value = false
  userFormError.value = ''
  permissionEditor.visible = false
  passwordEditor.visible = false
  loadUsersAndRoots()
}

function closeUserManage() {
  if (creatingUser.value || permissionEditor.saving || passwordEditor.saving) return
  userManageModal.value = false
  userFormVisible.value = false
  permissionEditor.visible = false
  passwordEditor.visible = false
  userFormError.value = ''
  userManageError.value = ''
}

function startAddUser() {
  userForm.username = ''
  userForm.displayName = ''
  userForm.password = ''
  userForm.role = 'USER'
  userFormError.value = ''
  permissionEditor.visible = false
  passwordEditor.visible = false
  userFormVisible.value = true
}

async function saveUser() {
  if (creatingUser.value) return
  const username = userForm.username.trim()
  if (!username) {
    userFormError.value = '请输入用户名'
    return
  }
  if (!userForm.password || userForm.password.length < 4) {
    userFormError.value = '密码长度至少 4 位'
    return
  }
  creatingUser.value = true
  userFormError.value = ''
  try {
    await adminApi.createUser({
      username,
      displayName: userForm.displayName.trim() || username,
      password: userForm.password,
      role: userForm.role,
      enabled: true
    })
    userFormVisible.value = false
    showToast(`已创建用户：${username}`, 'success')
    await loadUsersAndRoots()
  } catch (error) {
    userFormError.value = error.message || '创建用户失败'
  } finally {
    creatingUser.value = false
  }
}

async function toggleUserEnabled(user) {
  try {
    await adminApi.updateUser(user.id, {
      displayName: user.displayName,
      role: user.role,
      enabled: !user.enabled
    })
    await loadUsersAndRoots()
  } catch (error) {
    showToast(error.message || '修改用户状态失败', 'error')
  }
}

async function removeUser(user) {
  if (!window.confirm(`确认删除用户「${user.username}」？该用户的登录会话和目录权限会一并删除。`)) return
  try {
    await adminApi.deleteUser(user.id)
    showToast(`已删除用户：${user.username}`, 'success')
    await loadUsersAndRoots()
  } catch (error) {
    showToast(error.message || '删除用户失败', 'error')
  }
}

function permissionValue(rootName, permission) {
  return Array.isArray(permissionEditor.values[rootName])
    && permissionEditor.values[rootName].includes(permission)
}

function togglePermissionValue(rootName, permission, checked) {
  const current = new Set(permissionEditor.values[rootName] || [])
  if (checked) current.add(permission)
  else current.delete(permission)
  permissionEditor.values[rootName] = ['READ', 'WRITE', 'DELETE'].filter((item) => current.has(item))
}

function userPermissionSummary(user) {
  if (user.role === 'ADMIN') return '全部共享目录（管理员）'
  const entries = Object.entries(user.permissions || {})
  const pathRules = Array.isArray(user.pathPermissions) ? user.pathPermissions : []
  const parts = entries.map(([root, perms]) => `${root}: ${perms.join(' / ')}`)
  pathRules.forEach((rule) => {
    const perms = Array.isArray(rule.permissions) && rule.permissions.length ? rule.permissions.join(' / ') : '无权限'
    parts.push(`${rule.root}:/${rule.path} → ${perms}`)
  })
  if (!parts.length) return '未分配共享目录权限'
  return parts.join('；')
}

function pathRuleValue(rule, permission) {
  return Array.isArray(rule.permissions) && rule.permissions.includes(permission)
}

function togglePathRuleValue(rule, permission, checked) {
  const current = new Set(rule.permissions || [])
  if (checked) current.add(permission)
  else current.delete(permission)
  rule.permissions = ['READ', 'WRITE', 'DELETE'].filter((item) => current.has(item))
}

function addPathRule() {
  const defaultRoot = userManageRoots.value[0]?.name || ''
  permissionEditor.pathRules.push({ root: defaultRoot, path: '', permissions: ['READ'] })
  permissionEditor.error = ''
}

function removePathRule(index) {
  permissionEditor.pathRules.splice(index, 1)
  permissionEditor.error = ''
}

function openPermissionEditor(user) {
  userFormVisible.value = false
  passwordEditor.visible = false
  permissionEditor.visible = true
  permissionEditor.userId = user.id
  permissionEditor.username = user.username
  permissionEditor.error = ''
  permissionEditor.values = {}
  permissionEditor.pathRules = (Array.isArray(user.pathPermissions) ? user.pathPermissions : []).map((rule) => ({
    root: rule.root,
    path: rule.path,
    permissions: Array.isArray(rule.permissions) ? [...rule.permissions] : []
  }))
  userManageRoots.value.forEach((root) => {
    const existing = Array.isArray(user.permissions?.[root.name]) ? user.permissions[root.name] : []
    permissionEditor.values[root.name] = [...existing]
  })
}

async function savePermissionEditor() {
  if (permissionEditor.saving || !permissionEditor.userId) return
  permissionEditor.saving = true
  permissionEditor.error = ''
  const payload = {}
  userManageRoots.value.forEach((root) => {
    const permissions = permissionEditor.values[root.name] || []
    if (permissions.length) payload[root.name] = permissions
  })
  const pathRules = []
  for (const rule of permissionEditor.pathRules) {
    const rulePath = (rule.path || '').trim().replace(/\\/g, '/').replace(/^\/+|\/+$/g, '')
    if (!rule.root) {
      permissionEditor.error = '请为每条子目录规则选择共享目录'
      return
    }
    if (!rulePath) {
      permissionEditor.error = '子目录规则路径不能为空，例如 docs/公开资料'
      return
    }
    pathRules.push({ root: rule.root, path: rulePath, permissions: [...(rule.permissions || [])] })
  }
  try {
    await adminApi.updateUserPermissions(permissionEditor.userId, payload, pathRules)
    permissionEditor.visible = false
    showToast(`已更新用户权限：${permissionEditor.username}`, 'success')
    await loadUsersAndRoots()
  } catch (error) {
    permissionEditor.error = error.message || '保存权限失败'
  } finally {
    permissionEditor.saving = false
  }
}

function openPasswordEditor(user) {
  userFormVisible.value = false
  permissionEditor.visible = false
  passwordEditor.visible = true
  passwordEditor.userId = user.id
  passwordEditor.username = user.username
  passwordEditor.password = ''
  passwordEditor.error = ''
}

async function savePasswordEditor() {
  if (passwordEditor.saving || !passwordEditor.userId) return
  if (!passwordEditor.password || passwordEditor.password.length < 4) {
    passwordEditor.error = '密码长度至少 4 位'
    return
  }
  passwordEditor.saving = true
  passwordEditor.error = ''
  try {
    await adminApi.resetUserPassword(passwordEditor.userId, passwordEditor.password)
    passwordEditor.visible = false
    showToast(`已重置密码：${passwordEditor.username}`, 'success')
  } catch (error) {
    passwordEditor.error = error.message || '重置密码失败'
  } finally {
    passwordEditor.saving = false
  }
}

async function loadRoots() {
  loadingRoots.value = true
  try {
    const data = await adminApi.roots()
    roots.value = Array.isArray(data) ? data : []
    if (!roots.value.length) {
      if (activeController) activeController.abort()
      browseToken++
      currentRoot.value = ''
      currentPath.value = ''
      searchInput.value = ''
      activeQuery.keyword = ''
      activeQuery.scope = 'all'
      activeQuery.fileType = ''
      scopeInput.value = 'all'
      fileTypeInput.value = ''
      entries.value = []
      total.value = 0
      hasMore.value = false
      loadingInitial.value = false
      loadMoreError.value = ''
      errorMessage.value = '没有可用的共享目录，可在 application.yml 中配置 file-hub.roots，或在页面“管理目录”中新增动态共享目录'
      return
    }
    if (currentRoot.value && !roots.value.some((root) => root.name === currentRoot.value)) {
      currentRoot.value = ''
      currentPath.value = ''
      searchInput.value = ''
      activeQuery.keyword = ''
      activeQuery.scope = 'all'
      activeQuery.fileType = ''
      fileTypeInput.value = ''
    }
    if (!currentRoot.value) {
      currentPath.value = ''
      if (!activeQuery.keyword) activeQuery.scope = 'all'
      scopeInput.value = 'all'
      activeQuery.fileType = ''
      fileTypeInput.value = ''
    }
    await reloadEntries()
  } catch (error) {
    errorMessage.value = error.message || '加载共享目录失败'
    showToast(errorMessage.value, 'error')
  } finally {
    loadingRoots.value = false
    await nextTick()
    updateViewport()
  }
}

function resetRootForm() {
  rootFormVisible.value = false
  editingRootName.value = ''
  rootForm.name = ''
  rootForm.path = ''
  rootForm.missingPolicy = 'fail'
  rootFormError.value = ''
}

function openRootManage() {
  rootManageModal.value = true
  rootManagementError.value = ''
  pendingRootDelete.value = null
  rootDeleteError.value = ''
  rootManageToken++
  resetRootForm()
  loadRootManagement()
}

function closeRootManage() {
  if (savingRoot.value || deletingRoot.value) return
  rootManageModal.value = false
  rootManageToken++
  loadingRootManagement.value = false
  rootManagementError.value = ''
  pendingRootDelete.value = null
  rootDeleteError.value = ''
  resetRootForm()
}

async function loadRootManagement() {
  const token = ++rootManageToken
  loadingRootManagement.value = true
  rootManagementError.value = ''
  try {
    const [options, list] = await Promise.all([adminApi.rootOptions(), adminApi.roots()])
    if (token !== rootManageToken) return
    rootOptions.dynamicEnabled = Boolean(options?.dynamicEnabled)
    rootOptions.dynamicRootsFile = options?.dynamicRootsFile || ''
    managedRoots.value = Array.isArray(list) ? list : []
  } catch (error) {
    if (token !== rootManageToken) return
    rootManagementError.value = error.message || '加载共享目录配置失败'
  } finally {
    if (token === rootManageToken) {
      loadingRootManagement.value = false
    }
  }
}

function startAddRoot() {
  resetRootForm()
  pendingRootDelete.value = null
  rootDeleteError.value = ''
  rootFormVisible.value = true
  nextTick(() => rootNameInput.value?.focus())
}

function startEditRoot(root) {
  resetRootForm()
  pendingRootDelete.value = null
  rootDeleteError.value = ''
  editingRootName.value = root.name
  rootForm.name = root.name
  rootForm.path = root.path || ''
  rootForm.missingPolicy = root.missingPolicy || 'fail'
  rootFormVisible.value = true
  nextTick(() => rootPathInput.value?.focus())
}

function cancelRootForm() {
  if (savingRoot.value) return
  resetRootForm()
}

function rootChangeMessage(result, prefix) {
  const parts = [prefix]
  const invalidated = Number(result?.invalidatedLinks) || 0
  const removedSessions = Number(result?.removedUploadSessions) || 0
  const warnings = Array.isArray(result?.warnings) ? result.warnings : []
  if (invalidated > 0) parts.push(`${invalidated} 个旧下载链接已失效`)
  if (removedSessions > 0) parts.push(`已清理 ${removedSessions} 个未完成上传任务`)
  if (warnings.length) parts.push(`有 ${warnings.length} 项临时文件清理失败，请查看服务端日志`)
  return parts.join('，')
}

async function refreshAfterRootChange(result, { deleted = false, edited = false } = {}) {
  const changedName = result?.name || ''
  if (deleted && currentRoot.value === changedName) {
    currentRoot.value = ''
    currentPath.value = ''
    searchInput.value = ''
    activeQuery.keyword = ''
    activeQuery.scope = 'all'
    activeQuery.fileType = ''
    scopeInput.value = 'all'
    fileTypeInput.value = ''
  } else if (edited && currentRoot.value === changedName) {
    currentPath.value = ''
  }
  try {
    const data = await adminApi.roots()
    managedRoots.value = Array.isArray(data) ? data : []
    await loadRoots()
  } catch (error) {
    rootManagementError.value = error.message || '目录操作已完成，但刷新共享目录列表失败'
    showToast(rootManagementError.value, 'error')
  }
}

async function saveRoot() {
  if (savingRoot.value) return
  const wasEditing = Boolean(editingRootName.value)
  const editedName = editingRootName.value
  const name = rootForm.name.trim()
  const path = rootForm.path.trim()
  if (!name) {
    rootFormError.value = '请输入目录名称'
    return
  }
  if (!path) {
    rootFormError.value = '请输入目录路径'
    return
  }
  savingRoot.value = true
  rootFormError.value = ''
  try {
    const result = wasEditing
      ? await adminApi.updateRoot(editedName, { path, missingPolicy: rootForm.missingPolicy })
      : await adminApi.addRoot({ name, path, missingPolicy: rootForm.missingPolicy })
    const changedName = result?.name || name
    resetRootForm()
    pendingRootDelete.value = null
    const prefix = wasEditing ? `已修改共享目录「${changedName}」` : `已新增共享目录「${changedName}」`
    const hasWarnings = Array.isArray(result?.warnings) && result.warnings.length > 0
    showToast(rootChangeMessage(result, prefix), hasWarnings ? 'error' : 'success')
    await refreshAfterRootChange(result, { edited: wasEditing })
  } catch (error) {
    rootFormError.value = error.message || (wasEditing ? '修改共享目录失败' : '新增共享目录失败')
  } finally {
    savingRoot.value = false
  }
}

function askDeleteRoot(root) {
  resetRootForm()
  rootDeleteError.value = ''
  pendingRootDelete.value = root
}

function cancelDeleteRoot() {
  if (deletingRoot.value) return
  pendingRootDelete.value = null
  rootDeleteError.value = ''
}

async function confirmDeleteRoot() {
  if (deletingRoot.value) return
  const root = pendingRootDelete.value
  if (!root) return
  deletingRoot.value = true
  rootDeleteError.value = ''
  try {
    const result = await adminApi.deleteRoot(root.name)
    pendingRootDelete.value = null
    const changedName = result?.name || root.name
    const hasWarnings = Array.isArray(result?.warnings) && result.warnings.length > 0
    showToast(rootChangeMessage(result, `已删除共享目录「${changedName}」`), hasWarnings ? 'error' : 'success')
    await refreshAfterRootChange(result, { deleted: true })
  } catch (error) {
    rootDeleteError.value = error.message || '删除共享目录失败'
  } finally {
    deletingRoot.value = false
  }
}

function retryLoad() {
  if (!roots.value.length) {
    loadRoots()
  } else {
    reloadEntries()
  }
}

async function refreshView() {
  if (!currentRoot.value) {
    await loadRoots()
  } else {
    await reloadEntries()
  }
}

async function navigateTo(rootName, path) {
  rememberCurrentScroll()
  clearSelection()
  const goingToRoot = Boolean(rootName)
  currentRoot.value = goingToRoot ? rootName : ''
  currentPath.value = goingToRoot ? (path || '') : ''
  searchInput.value = ''
  scopeInput.value = goingToRoot ? 'directory' : 'all'
  fileTypeInput.value = ''
  activeQuery.keyword = ''
  activeQuery.scope = goingToRoot ? 'directory' : 'all'
  activeQuery.fileType = ''
  activeQuery.sort = sortInput.value
  activeQuery.order = orderInput.value
  await reloadEntries()
}

function selectRoot(name) {
  if (!name) {
    navigateTo('', '')
    return
  }
  navigateTo(name, '')
}

function openCrumb(crumb) {
  navigateTo(crumb.root, crumb.path)
}

function goUp() {
  if (!currentRoot.value) return
  if (!currentPath.value) {
    navigateTo('', '')
    return
  }
  const segments = pathSegments.value.slice(0, -1)
  navigateTo(currentRoot.value, segments.join('/'))
}

function openEntry(entry) {
  if (entry.type !== 'directory') return
  navigateTo(entryRoot(entry), entry.path)
}

function applySearch() {
  clearSelection()
  activeQuery.keyword = searchInput.value.trim()
  if (!currentRoot.value) {
    scopeInput.value = 'all'
    activeQuery.scope = 'all'
    fileTypeInput.value = ''
    activeQuery.fileType = ''
  } else {
    activeQuery.scope = scopeInput.value
    activeQuery.fileType = fileTypeInput.value
  }
  activeQuery.sort = sortInput.value
  activeQuery.order = orderInput.value
  reloadEntries()
}

function clearSearch() {
  searchInput.value = ''
  fileTypeInput.value = ''
  scopeInput.value = currentRoot.value ? 'directory' : 'all'
  applySearch()
}

function toggleOrder() {
  clearSelection()
  orderInput.value = orderInput.value === 'asc' ? 'desc' : 'asc'
  applySearch()
}

function downloadEntry(entry) {
  if (entry.type !== 'file') return
  const link = document.createElement('a')
  link.href = adminApi.downloadUrl(entryRoot(entry), entry.path)
  link.download = entry.name
  document.body.appendChild(link)
  link.click()
  link.remove()
  showToast(`开始下载：${entry.name}`, 'success')
}

function triggerFileUpload() {
  fileInput.value?.click()
}

function triggerFolderUpload() {
  folderInput.value?.click()
}

function warnNoUploadRoot() {
  showToast(roots.value.length ? '请先进入一个共享目录后再上传' : '当前没有可用的共享目录', 'error')
}

function onFilesPicked(event) {
  const files = Array.from(event.target.files || [])
  event.target.value = ''
  if (!files.length) return
  if (!currentRoot.value) {
    warnNoUploadRoot()
    return
  }
  if (!canWriteCurrentRoot()) {
    showToast('当前共享目录只有只读权限，无法上传', 'error')
    return
  }
  addFiles(currentRoot.value, currentPath.value, files)
  showToast(`已添加上传任务：${files.length} 个文件`, 'info')
}

function onFolderPicked(event) {
  const files = Array.from(event.target.files || [])
  event.target.value = ''
  if (!files.length) return
  if (!currentRoot.value) {
    warnNoUploadRoot()
    return
  }
  if (!canWriteCurrentRoot()) {
    showToast('当前共享目录只有只读权限，无法上传', 'error')
    return
  }
  addFiles(currentRoot.value, currentPath.value, files)
  showToast(`已添加文件夹上传任务：${files.length} 个文件`, 'info')
}

function handleDrop(event) {
  dragging.value = false
  const files = Array.from(event.dataTransfer?.files || [])
  if (!files.length) return
  if (!currentRoot.value) {
    warnNoUploadRoot()
    return
  }
  if (!canWriteCurrentRoot()) {
    showToast('当前共享目录只有只读权限，无法上传', 'error')
    return
  }
  addFiles(currentRoot.value, currentPath.value, files)
  showToast(`已添加上传任务：${files.length} 个文件`, 'info')
}

function openNewFolder() {
  if (!currentRoot.value) return
  if (!canWriteCurrentRoot()) {
    showToast('当前共享目录只有只读权限，无法新建文件夹', 'error')
    return
  }
  newFolderName.value = ''
  newFolderError.value = ''
  newFolderModal.value = true
}

function closeNewFolder() {
  if (creatingFolder.value) return
  newFolderModal.value = false
}

async function createFolder() {
  const name = newFolderName.value.trim()
  if (!name) {
    newFolderError.value = '请输入文件夹名称'
    return
  }
  if (name === '.' || name === '..' || name.includes('/') || name.includes('\\')) {
    newFolderError.value = '文件夹名称不能包含路径分隔符，也不能是 . 或 ..'
    return
  }
  creatingFolder.value = true
  newFolderError.value = ''
  try {
    await adminApi.createDirectory(currentRoot.value, joinPath(currentPath.value, name))
    newFolderModal.value = false
    showToast(`已创建文件夹：${name}`, 'success')
    await reloadEntries()
  } catch (error) {
    newFolderError.value = error.message || '创建文件夹失败'
  } finally {
    creatingFolder.value = false
  }
}

function askDelete(entry) {
  pendingDelete.value = entry
  deleteRecursive.value = false
  deleteError.value = ''
}

function closeDelete() {
  if (deleting.value) return
  pendingDelete.value = null
  deleteRecursive.value = false
  deleteError.value = ''
}

async function confirmDelete() {
  const entry = pendingDelete.value
  if (!entry) return
  deleting.value = true
  deleteError.value = ''
  try {
    const recursive = entry.type === 'directory' && deleteRecursive.value
    await adminApi.deleteEntry(entryRoot(entry), entry.path, recursive)
    const key = entryKey(entry)
    if (selectedKeys.value.has(key)) {
      const next = new Set(selectedKeys.value)
      next.delete(key)
      selectedKeys.value = next
    }
    pendingDelete.value = null
    deleteRecursive.value = false
    showToast(`已删除：${entry.name}`, 'success')
    await reloadEntries()
  } catch (error) {
    deleteError.value = error.message || '删除失败'
    showToast(deleteError.value, 'error')
  } finally {
    deleting.value = false
  }
}

function askBatchDelete() {
  if (!selectedEntries.value.length) return
  batchDeleteRecursive.value = false
  pendingBatchDelete.value = true
}

function closeBatchDelete() {
  if (batchDeleting.value) return
  pendingBatchDelete.value = false
}

async function confirmBatchDelete() {
  const targets = selectedEntries.value
  if (!targets.length) return
  batchDeleting.value = true
  try {
    const result = await adminApi.deleteEntries(
      targets.map((entry) => ({ root: entryRoot(entry), path: entry.path })),
      batchDeleteRecursive.value
    )
    const deleted = Array.isArray(result?.deleted) ? result.deleted : []
    const failed = Array.isArray(result?.failed) ? result.failed : []
    const deletedKeys = new Set(deleted.map((item) => `${item.root || ''}\u0000${item.path || ''}`))
    const remaining = new Set([...selectedKeys.value].filter((key) => !deletedKeys.has(key)))
    pendingBatchDelete.value = false
    if (failed.length) {
      const first = failed[0]
      selectedKeys.value = remaining
      selectMode.value = remaining.size > 0
      showToast(`已删除 ${deleted.length} 项，${failed.length} 项失败：${first.message || '删除失败'}`, 'error')
    } else {
      clearSelection()
      showToast(`已删除 ${deleted.length} 项`, 'success')
    }
    await reloadEntries()
  } catch (error) {
    showToast(error.message || '批量删除失败', 'error')
  } finally {
    batchDeleting.value = false
  }
}

function pickFileForTask(task) {
  const input = document.createElement('input')
  input.type = 'file'
  input.style.display = 'none'
  input.onchange = () => {
    const file = input.files?.[0]
    if (file) {
      const accepted = attachFileToTask(task, file)
      if (!accepted) {
        showToast(task.error || '所选文件与任务不匹配', 'error')
      } else {
        showToast(`已选择文件，继续上传：${task.fileName}`, 'info')
      }
    }
    input.remove()
  }
  document.body.appendChild(input)
  input.click()
}

function taskPercent(task) {
  if (task.status === 'done') return 100
  if (!task.size) return task.status === 'done' ? 100 : 0
  return Math.min(100, Math.max(0, (task.uploadedBytes / task.size) * 100))
}

function taskStatusLabel(task) {
  return statusLabels[task.status] || task.status
}

function taskLocation(task) {
  return `${task.root}:/${task.targetPath ? task.targetPath + '/' : ''}${task.fileName}`
}


// ===== 文件管理增强：重命名 / 移动复制 / 打包下载 / 收藏 / 回收站 / 分享 / 更新 =====
const favorites = ref([])
const archiveBusy = ref(false)
const updateFileInput = ref(null)
const favoriteKeys = computed(() => new Set(
  favorites.value.map((fav) => `${fav.root}:${(fav.path || '').toLowerCase()}`)
))
const isCurrentDirFavorite = computed(() => Boolean(currentRoot.value && currentPath.value)
  && favoriteKeys.value.has(`${currentRoot.value}:${currentPath.value.toLowerCase()}`))

function favoriteKeyOf(entry) {
  return `${entryRoot(entry)}:${(entry.path || '').toLowerCase()}`
}

function isFavoriteEntry(entry) {
  return !entry.isVirtualRootEntry && favoriteKeys.value.has(favoriteKeyOf(entry))
}

async function loadFavorites() {
  try {
    favorites.value = (await adminApi.favorites()) || []
  } catch {
    favorites.value = []
  }
}

async function toggleFavoriteEntry(entry) {
  if (entry.isVirtualRootEntry) return
  try {
    if (isFavoriteEntry(entry)) {
      await adminApi.removeFavorite(entryRoot(entry), entry.path)
      showToast(`已取消收藏：${entry.name}`, 'info')
    } else {
      await adminApi.addFavorite(entryRoot(entry), entry.path)
      showToast(`已收藏：${entry.name}`, 'success')
    }
    await loadFavorites()
  } catch (error) {
    showToast(error.message || '收藏操作失败', 'error')
  }
}

async function removeFavorite(fav) {
  try {
    await adminApi.removeFavorite(fav.root, fav.path)
    showToast(`已移除收藏：${fav.name}`, 'info')
    await loadFavorites()
  } catch (error) {
    showToast(error.message || '移除收藏失败', 'error')
  }
}

function openFavorite(fav) {
  if (fav.directory) {
    navigateTo(fav.root, fav.path)
  } else {
    const parent = fav.path.split('/').slice(0, -1).join('/')
    navigateTo(fav.root, parent)
  }
}

async function toggleCurrentFavorite() {
  if (!currentRoot.value || !currentPath.value) return
  const path = currentPath.value
  const key = `${currentRoot.value}:${path.toLowerCase()}`
  try {
    if (favoriteKeys.value.has(key)) {
      await adminApi.removeFavorite(currentRoot.value, path)
      showToast('已取消收藏当前目录', 'info')
    } else {
      await adminApi.addFavorite(currentRoot.value, path)
      showToast('已收藏当前目录', 'success')
    }
    await loadFavorites()
  } catch (error) {
    showToast(error.message || '收藏操作失败', 'error')
  }
}

// 重命名
const renameDialog = reactive({ visible: false, root: '', path: '', name: '', error: '', saving: false })

function openRenameDialog(entry) {
  renameDialog.visible = true
  renameDialog.root = entryRoot(entry)
  renameDialog.path = entry.path
  renameDialog.name = entry.name
  renameDialog.error = ''
  renameDialog.saving = false
}

function closeRenameDialog() {
  if (renameDialog.saving) return
  renameDialog.visible = false
}

async function submitRename() {
  const name = (renameDialog.name || '').trim()
  if (!name) {
    renameDialog.error = '名称不能为空'
    return
  }
  renameDialog.saving = true
  renameDialog.error = ''
  try {
    await adminApi.renameEntry(renameDialog.root, renameDialog.path, name)
    renameDialog.visible = false
    showToast(`已重命名为：${name}`, 'success')
    clearSelection()
    await loadFavorites()
    await reloadEntries()
  } catch (error) {
    renameDialog.error = error.message || '重命名失败'
  } finally {
    renameDialog.saving = false
  }
}

// 解压压缩包（后台任务 + 进度轮询）
const extractDialog = reactive({
  visible: false, root: '', path: '', name: '', password: '', error: '', busy: false,
  taskId: '', percent: 0, processedBytes: 0, totalBytes: 0, processedEntries: 0, totalEntries: 0
})
let extractPollTimer = null
let extractPollToken = 0

function stopExtractPolling() {
  if (extractPollTimer) {
    clearTimeout(extractPollTimer)
    extractPollTimer = null
  }
  extractPollToken += 1
}

function isExtractableEntry(entry) {
  return Boolean(entry) && entry.type === 'file' && entryFileTypeKey(entry) === 'archive'
}

function openExtractDialog(entry) {
  if (!isExtractableEntry(entry)) return
  stopExtractPolling()
  extractDialog.visible = true
  extractDialog.root = entryRoot(entry)
  extractDialog.path = entry.path
  extractDialog.name = entry.name
  extractDialog.password = ''
  extractDialog.error = ''
  extractDialog.busy = false
  extractDialog.taskId = ''
  extractDialog.percent = 0
  extractDialog.processedBytes = 0
  extractDialog.totalBytes = 0
  extractDialog.processedEntries = 0
  extractDialog.totalEntries = 0
}

function closeExtractDialog() {
  if (extractDialog.busy) return
  stopExtractPolling()
  extractDialog.visible = false
}

function applyExtractProgress(task) {
  if (!task) return
  extractDialog.taskId = task.taskId || extractDialog.taskId
  extractDialog.percent = Math.max(0, Math.min(100, Number(task.percent) || 0))
  extractDialog.processedBytes = Number(task.processedBytes) || 0
  extractDialog.totalBytes = Number(task.totalBytes) || 0
  extractDialog.processedEntries = Number(task.processedEntries) || 0
  extractDialog.totalEntries = Number(task.totalEntries) || 0
}

async function submitExtract() {
  if (extractDialog.busy) return
  stopExtractPolling()
  const token = extractPollToken
  extractDialog.busy = true
  extractDialog.error = ''
  extractDialog.taskId = ''
  extractDialog.percent = 0
  extractDialog.processedBytes = 0
  extractDialog.totalBytes = 0
  extractDialog.processedEntries = 0
  extractDialog.totalEntries = 0
  try {
    const started = await adminApi.startExtractTask(extractDialog.root, extractDialog.path, (extractDialog.password || '').trim())
    if (token !== extractPollToken) return
    applyExtractProgress(started)
    await pollExtractTask(token)
  } catch (error) {
    if (token !== extractPollToken) return
    extractDialog.error = error.message || '解压失败'
    extractDialog.busy = false
  }
}

async function pollExtractTask(token) {
  if (token !== extractPollToken) return
  let task
  try {
    task = await adminApi.getExtractTask(extractDialog.taskId)
  } catch (error) {
    if (token !== extractPollToken) return
    extractDialog.error = error.message || '读取解压进度失败'
    extractDialog.busy = false
    return
  }
  if (token !== extractPollToken) return
  applyExtractProgress(task)
  if (task.state === 'SUCCESS') {
    extractDialog.busy = false
    extractDialog.visible = false
    extractDialog.password = ''
    const name = task.result?.targetName || task.targetName || '同名文件夹'
    showToast(`已解压到：${name}`, 'success')
    reloadEntries().catch(() => {})
    return
  }
  if (task.state === 'FAILED') {
    extractDialog.busy = false
    extractDialog.error = task.error || '解压失败'
    return
  }
  extractPollTimer = setTimeout(() => { pollExtractTask(token) }, 400)
}

// 移动 / 复制（目录选择器：打开时定位到当前目录，可进入子目录或直接新建文件夹）
const moveCopyDialog = reactive({
  visible: false, mode: 'move', items: [], targetRoot: '', targetPath: '',
  busy: false, error: '',
  directories: [], loading: false, loadError: '', loadToken: 0, hasMoreDirectories: false,
  newFolderVisible: false, newFolderName: '', newFolderError: '', creatingFolder: false
})
const moveCopyNewFolderInput = ref(null)
const moveCopySegments = computed(() => (moveCopyDialog.targetPath ? moveCopyDialog.targetPath.split('/').filter(Boolean) : []))
const moveCopySelectionKeys = computed(() => new Set(moveCopyDialog.items.map((item) => `${item.root}\u0000${item.path}`)))
const moveCopyTargetLabel = computed(() => {
  const root = moveCopyDialog.targetRoot || ''
  return moveCopyDialog.targetPath ? `${root}:/${moveCopyDialog.targetPath}` : `${root}:/（根目录）`
})

function moveCopyIsSelected(entry) {
  return moveCopySelectionKeys.value.has(`${moveCopyDialog.targetRoot}\u0000${entry.path}`)
}

function openMoveCopy(mode) {
  if (!selectedEntries.value.length) return
  moveCopyDialog.mode = mode
  moveCopyDialog.items = selectedEntries.value.map((entry) => ({ root: entryRoot(entry), path: entry.path }))
  moveCopyDialog.targetRoot = currentRoot.value || (roots.value[0]?.name || '')
  moveCopyDialog.targetPath = currentRoot.value ? currentPath.value : ''
  moveCopyDialog.busy = false
  moveCopyDialog.error = ''
  moveCopyDialog.directories = []
  moveCopyDialog.loading = false
  moveCopyDialog.loadError = ''
  moveCopyDialog.hasMoreDirectories = false
  moveCopyDialog.newFolderVisible = false
  moveCopyDialog.newFolderName = ''
  moveCopyDialog.newFolderError = ''
  moveCopyDialog.creatingFolder = false
  moveCopyDialog.visible = true
  loadMoveCopyDirectories()
}

function closeMoveCopy() {
  if (moveCopyDialog.busy) return
  moveCopyDialog.visible = false
  moveCopyDialog.loadToken++
}

async function loadMoveCopyDirectories() {
  if (!moveCopyDialog.targetRoot) return
  const token = ++moveCopyDialog.loadToken
  moveCopyDialog.loading = true
  moveCopyDialog.loadError = ''
  try {
    const data = await adminApi.browse({
      root: moveCopyDialog.targetRoot,
      path: moveCopyDialog.targetPath,
      fileType: 'directory',
      sort: 'name',
      order: 'asc',
      page: 0,
      size: 500
    })
    if (token !== moveCopyDialog.loadToken) return
    if (typeof data.path === 'string') moveCopyDialog.targetPath = data.path
    moveCopyDialog.directories = Array.isArray(data.entries)
      ? data.entries.filter((entry) => entry.type === 'directory')
      : []
    moveCopyDialog.hasMoreDirectories = Boolean(data.hasMore)
  } catch (error) {
    if (token !== moveCopyDialog.loadToken) return
    moveCopyDialog.directories = []
    moveCopyDialog.loadError = error.message || '加载文件夹失败'
  } finally {
    if (token === moveCopyDialog.loadToken) moveCopyDialog.loading = false
  }
}

function moveCopyEnterPath(path) {
  if (moveCopyDialog.busy || moveCopyDialog.loading) return
  moveCopyDialog.targetPath = path
  moveCopyDialog.error = ''
  moveCopyDialog.newFolderVisible = false
  moveCopyDialog.newFolderError = ''
  loadMoveCopyDirectories()
}

function openMoveCopyDirectory(entry) {
  if (moveCopyIsSelected(entry)) return
  moveCopyEnterPath(entry.path)
}

function moveCopyGoUp() {
  if (!moveCopySegments.value.length) return
  const segments = moveCopySegments.value.slice(0, -1)
  moveCopyEnterPath(segments.join('/'))
}

function moveCopySelectRoot(rootName) {
  if (moveCopyDialog.busy || !rootName || rootName === moveCopyDialog.targetRoot) return
  moveCopyDialog.targetRoot = rootName
  moveCopyDialog.targetPath = ''
  moveCopyDialog.error = ''
  moveCopyDialog.newFolderVisible = false
  moveCopyDialog.newFolderError = ''
  loadMoveCopyDirectories()
}

function startMoveCopyNewFolder() {
  if (moveCopyDialog.busy) return
  moveCopyDialog.newFolderVisible = true
  moveCopyDialog.newFolderName = ''
  moveCopyDialog.newFolderError = ''
  nextTick(() => {
    if (moveCopyNewFolderInput.value) moveCopyNewFolderInput.value.focus()
  })
}

function cancelMoveCopyNewFolder() {
  if (moveCopyDialog.creatingFolder) return
  moveCopyDialog.newFolderVisible = false
  moveCopyDialog.newFolderName = ''
  moveCopyDialog.newFolderError = ''
}

async function createMoveCopyFolder() {
  if (moveCopyDialog.creatingFolder) return
  const name = moveCopyDialog.newFolderName.trim()
  if (!name) {
    moveCopyDialog.newFolderError = '请输入文件夹名称'
    return
  }
  if (name === '.' || name === '..' || name.includes('/') || name.includes('\\')) {
    moveCopyDialog.newFolderError = '文件夹名称不能包含路径分隔符，也不能是 . 或 ..'
    return
  }
  moveCopyDialog.creatingFolder = true
  moveCopyDialog.newFolderError = ''
  const createdPath = joinPath(moveCopyDialog.targetPath, name)
  try {
    await adminApi.createDirectory(moveCopyDialog.targetRoot, createdPath)
    moveCopyDialog.newFolderVisible = false
    moveCopyDialog.newFolderName = ''
    moveCopyDialog.targetPath = createdPath
    await loadMoveCopyDirectories()
  } catch (error) {
    moveCopyDialog.newFolderError = error.message || '创建文件夹失败'
  } finally {
    moveCopyDialog.creatingFolder = false
  }
}

async function submitMoveCopy() {
  if (!moveCopyDialog.targetRoot) {
    moveCopyDialog.error = '请选择目标共享目录'
    return
  }
  if (!moveCopyDialog.items.length) return
  const modeLabel = moveCopyDialog.mode === 'move' ? '移动' : '复制'
  moveCopyDialog.busy = true
  moveCopyDialog.error = ''
  try {
    const api = moveCopyDialog.mode === 'move' ? adminApi.moveEntries : adminApi.copyEntries
    const result = await api(moveCopyDialog.items, moveCopyDialog.targetRoot, (moveCopyDialog.targetPath || '').trim())
    const ok = result?.completed?.length || 0
    const failed = result?.failed || []
    moveCopyDialog.visible = false
    moveCopyDialog.loadToken++
    selectMode.value = false
    clearSelection()
    if (failed.length) {
      showToast(`${modeLabel}完成 ${ok} 项，${failed.length} 项失败：${failed[0].message || '操作失败'}`, 'error')
    } else {
      showToast(`已${modeLabel} ${ok} 项`, 'success')
    }
    await loadFavorites()
    await reloadEntries()
  } catch (error) {
    moveCopyDialog.error = error.message || `${modeLabel}失败`
  } finally {
    moveCopyDialog.busy = false
  }
}

async function downloadSelectedArchive() {
  const items = selectedEntries.value.map((entry) => ({ root: entryRoot(entry), path: entry.path }))
  if (!items.length || archiveBusy.value) return
  archiveBusy.value = true
  try {
    showToast(`正在打包 ${items.length} 项…`, 'info')
    const { blob, fileName } = await adminApi.archiveEntries(items)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = fileName
    document.body.appendChild(link)
    link.click()
    link.remove()
    setTimeout(() => URL.revokeObjectURL(url), 30000)
    showToast(`已开始下载打包文件：${fileName}`, 'success')
  } catch (error) {
    showToast(error.message || '打包下载失败', 'error')
  } finally {
    archiveBusy.value = false
  }
}

// 分享链接
const shareDialog = reactive({
  visible: false, loading: false, shares: [], target: null, ttlSeconds: 86400,
  password: '', creating: false, created: null, createdPassword: '', error: '', revokingCode: ''
})

async function openShareDialog(entry = null) {
  shareDialog.visible = true
  shareDialog.target = entry ? { root: entryRoot(entry), path: entry.path, name: entry.name } : null
  shareDialog.ttlSeconds = 86400
  shareDialog.password = ''
  shareDialog.created = null
  shareDialog.createdPassword = ''
  shareDialog.error = ''
  shareDialog.revokingCode = ''
  await loadShares()
}

function closeShareDialog() {
  if (shareDialog.creating) return
  shareDialog.visible = false
}

async function loadShares() {
  shareDialog.loading = true
  try {
    shareDialog.shares = (await adminApi.shares()) || []
  } catch (error) {
    shareDialog.error = error.message || '加载分享链接失败'
  } finally {
    shareDialog.loading = false
  }
}

async function submitShare() {
  const target = shareDialog.target
  if (!target) return
  const password = shareDialog.password || ''
  if (password && (password.length < 4 || password.length > 64)) {
    shareDialog.error = '提取密码长度需为 4-64 位，留空则无需密码'
    return
  }
  shareDialog.creating = true
  shareDialog.error = ''
  shareDialog.created = null
  shareDialog.createdPassword = ''
  try {
    const created = await adminApi.createShare(target.root, target.path, Number(shareDialog.ttlSeconds), password)
    shareDialog.created = created
    shareDialog.createdPassword = password
    showToast(password ? '带提取密码的分享链接已创建' : '分享链接已创建', 'success')
    await loadShares()
  } catch (error) {
    shareDialog.error = error.message || '创建分享链接失败'
  } finally {
    shareDialog.creating = false
  }
}

async function copyShareUrl(url) {
  try {
    await navigator.clipboard.writeText(url)
    showToast('链接已复制到剪贴板', 'success')
  } catch {
    window.prompt('复制分享链接', url)
  }
}

async function revokeShare(share) {
  if (!window.confirm(`确定撤销「${share.fileName || share.path}」的分享链接？撤销后链接立即失效。`)) return
  shareDialog.revokingCode = share.code
  try {
    await adminApi.revokeShare(share.code)
    showToast('已撤销分享链接', 'success')
    if (shareDialog.created && shareDialog.created.code === share.code) {
      shareDialog.created = null
    }
    await loadShares()
  } catch (error) {
    showToast(error.message || '撤销分享链接失败', 'error')
  } finally {
    shareDialog.revokingCode = ''
  }
}

// 回收站
const trashDialog = reactive({ visible: false, loading: false, items: [], error: '', busyId: '', emptying: false })

async function openTrashDialog() {
  trashDialog.visible = true
  trashDialog.error = ''
  await loadTrash()
}

function closeTrashDialog() {
  if (trashDialog.busyId || trashDialog.emptying) return
  trashDialog.visible = false
}

async function loadTrash() {
  trashDialog.loading = true
  try {
    trashDialog.items = (await adminApi.trash()) || []
  } catch (error) {
    trashDialog.error = error.message || '加载回收站失败'
  } finally {
    trashDialog.loading = false
  }
}

async function restoreTrashItem(item) {
  trashDialog.busyId = item.id
  try {
    await adminApi.restoreTrash(item.id)
    showToast(`已还原：${item.name}`, 'success')
    await loadTrash()
    await reloadEntries()
  } catch (error) {
    showToast(error.message || '还原失败', 'error')
    await loadTrash()
  } finally {
    trashDialog.busyId = ''
  }
}

async function purgeTrashItem(item) {
  if (!window.confirm(`永久删除「${item.name}」？删除后不可恢复。`)) return
  trashDialog.busyId = item.id
  try {
    await adminApi.purgeTrash(item.id)
    showToast(`已永久删除：${item.name}`, 'success')
    await loadTrash()
  } catch (error) {
    showToast(error.message || '永久删除失败', 'error')
  } finally {
    trashDialog.busyId = ''
  }
}

async function emptyTrashAll() {
  const rootNames = [...new Set(trashDialog.items.map((item) => item.root))]
  if (!rootNames.length) return
  if (!window.confirm(`确定清空回收站中全部 ${trashDialog.items.length} 项？此操作不可恢复。`)) return
  trashDialog.emptying = true
  try {
    let removed = 0
    const failures = []
    for (const rootName of rootNames) {
      try {
        const result = await adminApi.emptyTrash(rootName)
        removed += Number(result?.removed) || 0
      } catch (error) {
        failures.push(`${rootName}：${error.message || '失败'}`)
      }
    }
    if (failures.length) {
      showToast(`已清空 ${removed} 项，部分共享目录失败（${failures[0]}）`, 'error')
    } else {
      showToast(`已清空回收站 ${removed} 项`, 'success')
    }
    await loadTrash()
  } finally {
    trashDialog.emptying = false
  }
}

// 客户端更新管理
const updateDialog = reactive({
  visible: false, loading: false, items: [], error: '', uploading: false, progress: 0,
  file: null,
  form: { platform: 'android', versionName: '', versionCode: '', notes: '' }
})

function openUpdateDialog() {
  updateDialog.visible = true
  updateDialog.error = ''
  loadUpdates()
}

function closeUpdateDialog() {
  if (updateDialog.uploading) return
  updateDialog.visible = false
}

async function loadUpdates() {
  updateDialog.loading = true
  try {
    updateDialog.items = (await adminApi.updates()) || []
  } catch (error) {
    updateDialog.error = error.message || '加载更新信息失败'
  } finally {
    updateDialog.loading = false
  }
}

function onUpdateFileChange(event) {
  const file = event.target.files?.[0] || null
  updateDialog.file = file
  if (file) updateDialog.error = ''
  // 清空原生输入值，保证再次选择同一个文件也能触发 change；已选文件由 updateDialog.file 持有
  event.target.value = ''
}

async function submitUpdate() {
  const form = updateDialog.form
  const platform = (form.platform || '').trim()
  if (!/^[a-z0-9][a-z0-9_-]{0,31}$/.test(platform)) {
    updateDialog.error = '平台标识只能包含小写字母、数字、- 和 _，例如 android / windows / linux'
    return
  }
  if (!updateDialog.file) {
    updateDialog.error = '请选择更新包文件'
    return
  }
  if (!(form.versionName || '').trim()) {
    updateDialog.error = '请填写版本名，例如 1.27.0'
    return
  }
  updateDialog.uploading = true
  updateDialog.error = ''
  updateDialog.progress = 0
  try {
    await adminApi.uploadUpdate(platform, updateDialog.file, {
      versionName: form.versionName.trim(),
      versionCode: Number(form.versionCode) || 0,
      notes: form.notes || ''
    }, (percent) => {
      updateDialog.progress = percent
    })
    showToast(`已发布 ${platform} ${form.versionName.trim()}`, 'success')
    form.versionName = ''
    form.versionCode = ''
    form.notes = ''
    updateDialog.file = null
    if (updateFileInput.value) updateFileInput.value.value = ''
    await loadUpdates()
  } catch (error) {
    updateDialog.error = error.message || '上传更新包失败'
  } finally {
    updateDialog.uploading = false
  }
}

async function deleteUpdateItem(item) {
  if (!window.confirm(`删除 ${item.platform} 的更新包 ${item.versionName}？删除后客户端将无法检查到该更新。`)) return
  try {
    await adminApi.deleteUpdate(item.platform)
    showToast('已删除更新包', 'success')
    await loadUpdates()
  } catch (error) {
    showToast(error.message || '删除更新包失败', 'error')
  }
}

function closeDrawer() {
  uploadState.drawerOpen = false
}


// ---------- 审计日志 ----------
const AUDIT_ACTION_LABELS = {
  LOGIN: '登录',
  LOGOUT: '退出登录',
  KEY_LOGIN: '密钥登录',
  PASSWORD_CHANGE: '修改密码',
  KEY_REGISTER: '绑定登录密钥',
  KEY_DELETE: '删除登录密钥',
  USER_CREATE: '创建用户',
  USER_UPDATE: '修改用户',
  USER_DELETE: '删除用户',
  USER_RESET_PASSWORD: '重置用户密码',
  USER_CLEAR_KEYS: '清空用户密钥',
  PERMISSION_UPDATE: '修改目录权限',
  FOLDER_CREATE: '新建目录',
  FILE_UPLOAD: '上传文件',
  FILE_DELETE: '删除文件',
  FILE_RENAME: '重命名',
  FILE_MOVE: '移动',
  FILE_COPY: '复制',
  FILE_ARCHIVE: '打包下载',
  FILE_EXTRACT: '解压压缩包',
  TRASH_RESTORE: '还原回收站条目',
  TRASH_PURGE: '永久删除',
  TRASH_EMPTY: '清空回收站',
  SHARE_CREATE: '创建分享',
  SHARE_REVOKE: '撤销分享',
  ROOT_CREATE: '新增共享目录',
  ROOT_UPDATE: '修改共享目录',
  ROOT_DELETE: '删除共享目录',
  APP_UPDATE_PUBLISH: '发布客户端更新',
  APP_UPDATE_META: '更新版本说明',
  APP_UPDATE_DELETE: '删除客户端更新',
  AUDIT_CLEAR: '清空审计日志'
}
const AUDIT_OUTCOME_LABELS = { SUCCESS: '成功', FAILURE: '失败', DENIED: '拒绝' }

const auditDialog = reactive({
  visible: false,
  loading: false,
  clearing: false,
  error: '',
  items: [],
  total: 0,
  page: 1,
  size: 30,
  action: '',
  outcome: '',
  actor: '',
  root: '',
  keyword: ''
})
const auditTotalPages = computed(() => Math.max(1, Math.ceil(auditDialog.total / auditDialog.size)))

function openAuditDialog() {
  auditDialog.visible = true
  auditDialog.error = ''
  loadAuditLogs(1)
}

function closeAuditDialog() {
  if (auditDialog.clearing) return
  auditDialog.visible = false
}

async function loadAuditLogs(page = auditDialog.page) {
  auditDialog.loading = true
  auditDialog.error = ''
  auditDialog.page = Math.max(1, page)
  try {
    const params = { page: auditDialog.page, size: auditDialog.size }
    if (auditDialog.action) params.action = auditDialog.action
    if (auditDialog.outcome) params.outcome = auditDialog.outcome
    if (auditDialog.actor.trim()) params.actor = auditDialog.actor.trim()
    if (auditDialog.root.trim()) params.root = auditDialog.root.trim()
    if (auditDialog.keyword.trim()) params.keyword = auditDialog.keyword.trim()
    const result = await adminApi.audit(params)
    auditDialog.items = result?.items || []
    auditDialog.total = result?.total || 0
  } catch (error) {
    auditDialog.error = error.message || '加载审计日志失败'
  } finally {
    auditDialog.loading = false
  }
}

function searchAuditLogs() {
  loadAuditLogs(1)
}

function resetAuditFilters() {
  auditDialog.action = ''
  auditDialog.outcome = ''
  auditDialog.actor = ''
  auditDialog.root = ''
  auditDialog.keyword = ''
  loadAuditLogs(1)
}

async function clearAuditLogs() {
  if (auditDialog.clearing) return
  if (!window.confirm('确定清空全部审计日志？此操作不可恢复。')) return
  auditDialog.clearing = true
  auditDialog.error = ''
  try {
    await adminApi.clearAudit()
    await loadAuditLogs(1)
    showToast('审计日志已清空')
  } catch (error) {
    auditDialog.error = error.message || '清空审计日志失败'
  } finally {
    auditDialog.clearing = false
  }
}

// ---------- 存储面板 ----------
const STORAGE_TYPES = [
  { key: 'image', label: '图片' },
  { key: 'video', label: '视频' },
  { key: 'audio', label: '音频' },
  { key: 'document', label: '文档' },
  { key: 'archive', label: '压缩包' },
  { key: 'other', label: '其他' }
]
const storageDialog = reactive({ visible: false, loading: false, error: '', data: null })

const backupDialog = reactive({ visible: false, loading: false, error: '', items: [], creating: false, deleting: '' })

async function openBackupDialog() {
  backupDialog.visible = true
  backupDialog.error = ''
  await loadBackups()
}

function closeBackupDialog() {
  if (backupDialog.creating) return
  backupDialog.visible = false
}

async function loadBackups() {
  backupDialog.loading = true
  backupDialog.error = ''
  try {
    backupDialog.items = (await adminApi.backups()) || []
  } catch (error) {
    backupDialog.error = error.message || '加载备份列表失败'
  } finally {
    backupDialog.loading = false
  }
}

async function createBackupNow() {
  if (backupDialog.creating) return
  backupDialog.creating = true
  backupDialog.error = ''
  try {
    const created = await adminApi.createBackup()
    showToast(`已创建备份：${created.name}`, 'success')
    await loadBackups()
  } catch (error) {
    backupDialog.error = error.message || '创建备份失败'
  } finally {
    backupDialog.creating = false
  }
}

async function deleteBackupItem(item) {
  if (!window.confirm(`确定删除备份「${item.name}」？删除后不可恢复。`)) return
  backupDialog.deleting = item.name
  try {
    await adminApi.deleteBackup(item.name)
    showToast('已删除备份', 'success')
    await loadBackups()
  } catch (error) {
    showToast(error.message || '删除备份失败', 'error')
  } finally {
    backupDialog.deleting = ''
  }
}

function openStorageDialog() {
  storageDialog.visible = true
  loadStorageOverview(false)
}

function closeStorageDialog() {
  if (storageDialog.loading && !storageDialog.data) return
  storageDialog.visible = false
}

async function loadStorageOverview(refresh = false) {
  storageDialog.loading = true
  storageDialog.error = ''
  try {
    storageDialog.data = await adminApi.storageOverview(refresh)
  } catch (error) {
    storageDialog.error = error.message || '加载存储统计失败'
  } finally {
    storageDialog.loading = false
  }
}

function diskUsagePercent(root) {
  if (!root || !root.totalSpace) return 0
  return Math.min(100, Math.round(((root.totalSpace - root.freeSpace) / root.totalSpace) * 100))
}

function typePercent(root, key) {
  const total = root?.size || 0
  const size = root?.types?.[key]?.size || 0
  if (!total) return 0
  return Math.min(100, Math.round((size / total) * 100))
}

function openSettingsMenu(focusFirst = false) {
  settingsMenuOpen.value = true
  if (focusFirst) {
    nextTick(() => {
      settingsMenuRef.value?.querySelector('.settings-item:not(:disabled)')?.focus()
    })
  }
}

function closeSettingsMenu(restoreFocus = false) {
  if (!settingsMenuOpen.value) return
  settingsMenuOpen.value = false
  if (restoreFocus) nextTick(() => settingsMenuButton.value?.focus())
}

function toggleSettingsMenu() {
  if (settingsMenuOpen.value) closeSettingsMenu()
  else openSettingsMenu()
}

function runSettingsAction(action) {
  closeSettingsMenu()
  if (typeof action === 'function') action()
}

function handleSettingsTriggerKeydown(event) {
  if (event.key !== 'ArrowDown') return
  event.preventDefault()
  if (!settingsMenuOpen.value) openSettingsMenu()
  nextTick(() => {
    settingsMenuRef.value?.querySelector('.settings-item:not(:disabled)')?.focus()
  })
}

function handleSettingsMenuKeydown(event) {
  if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return
  const items = Array.from(settingsMenuRef.value?.querySelectorAll('.settings-item:not(:disabled)') || [])
  if (!items.length) return
  event.preventDefault()
  const currentIndex = items.indexOf(document.activeElement)
  let nextIndex = 0
  if (event.key === 'ArrowDown') nextIndex = currentIndex < 0 ? 0 : (currentIndex + 1) % items.length
  else if (event.key === 'ArrowUp') nextIndex = currentIndex <= 0 ? items.length - 1 : currentIndex - 1
  else if (event.key === 'End') nextIndex = items.length - 1
  items[nextIndex].focus()
}

function handleDocumentPointerDown(event) {
  if (!settingsMenuOpen.value) return
  if (settingsMenuRef.value?.contains(event.target)) return
  closeSettingsMenu()
}

function handleKeydown(event) {
  if (event.key !== 'Escape') return
  if (settingsMenuOpen.value) closeSettingsMenu(true)
  else if (newFolderModal.value) closeNewFolder()
  else if (pendingBatchDelete.value) closeBatchDelete()
  else if (pendingDelete.value) closeDelete()
  else if (userManageModal.value) closeUserManage()
  else if (rootManageModal.value) closeRootManage()
  else if (renameDialog.visible) closeRenameDialog()
  else if (moveCopyDialog.visible) closeMoveCopy()
  else if (shareDialog.visible) closeShareDialog()
  else if (trashDialog.visible) closeTrashDialog()
  else if (updateDialog.visible) closeUpdateDialog()
  else if (auditDialog.visible) closeAuditDialog()
  else if (storageDialog.visible) closeStorageDialog()
  else if (backupDialog.visible) closeBackupDialog()
  else if (uploadState.drawerOpen) closeDrawer()
}

onMounted(async () => {
  setUnauthorizedHandler(handleUnauthorized)
  unsubscribeFiles = onFilesChanged((event) => {
    if (!currentRoot.value) {
      if (activeQuery.keyword) reloadEntries()
      return
    }
    if (activeQuery.scope === 'all' || event.root === currentRoot.value) {
      reloadEntries()
    }
  })
  await bootstrapAuth()
  await nextTick()
  loadFavorites()
  if (typeof ResizeObserver !== 'undefined' && scrollContainer.value) {
    resizeObserver = new ResizeObserver(() => updateViewport())
    resizeObserver.observe(scrollContainer.value)
  }
  window.addEventListener('resize', updateViewport)
  document.addEventListener('keydown', handleKeydown)
  document.addEventListener('pointerdown', handleDocumentPointerDown)
})

onBeforeUnmount(() => {
  setUnauthorizedHandler(null)
  rootManageToken++
  if (activeController) activeController.abort()
  if (unsubscribeFiles) unsubscribeFiles()
  if (resizeObserver) resizeObserver.disconnect()
  window.removeEventListener('resize', updateViewport)
  document.removeEventListener('keydown', handleKeydown)
  document.removeEventListener('pointerdown', handleDocumentPointerDown)
  if (toastTimer) clearTimeout(toastTimer)
})
</script>

<template>
  <div v-if="authState.loading" class="auth-screen">
    <div class="auth-card auth-loading-card">
      <div class="auth-brand-mark">
        <img class="brand-logo" :src="appIconUrl" alt="" />
      </div>
      <h1>FileHub</h1>
      <p class="auth-subtitle">正在检查登录状态…</p>
      <span class="load-spinner"></span>
    </div>
  </div>

  <div v-else-if="authState.enabled && !authState.authenticated" class="auth-screen auth-screen-with-footer">
    <div class="auth-stage">
      <form class="auth-card" @submit.prevent="submitLogin">
        <div class="auth-brand-mark">
          <img class="brand-logo" :src="appIconUrl" alt="" />
        </div>
        <h1>登录 FileHub</h1>
        <p class="auth-subtitle">此服务已开启访问认证，请登录后继续</p>
        <label for="login-username">用户名</label>
        <input
          id="login-username"
          v-model="loginForm.username"
          class="text-input"
          type="text"
          autocomplete="username"
          placeholder="请输入用户名"
          :disabled="loginForm.submitting"
          autofocus
        />
        <label for="login-password">密码</label>
        <input
          id="login-password"
          v-model="loginForm.password"
          class="text-input"
          type="password"
          autocomplete="current-password"
          placeholder="请输入密码"
          :disabled="loginForm.submitting"
        />
        <p v-if="loginForm.error" class="form-error auth-error">{{ loginForm.error }}</p>
        <button class="btn primary auth-submit" type="submit" :disabled="loginForm.submitting">
          {{ loginForm.submitting ? '登录中…' : '登录' }}
        </button>
      </form>
    </div>
    <footer class="auth-page-footer" :title="serverVersionTitle">
      <span>FileHub</span>
      <span class="version-dot" aria-hidden="true">·</span>
      <span>{{ serverVersionText }}</span>
    </footer>
  </div>

  <div v-else class="app-shell">
    <header class="topbar">
      <div class="brand">
        <div class="brand-mark">
          <img class="brand-logo" :src="appIconUrl" alt="" />
        </div>
        <div class="brand-text">
          <strong>文件管理</strong>
          <span>FileHub</span>
        </div>
      </div>

      <div class="topbar-actions">
        <button class="btn ghost icon-only-mobile" title="刷新当前目录" :disabled="loadingInitial || loadingRoots" @click="refreshView">
          <AppIcon name="refresh" :size="18" />
          <span class="btn-label">刷新</span>
        </button>
        <button
          class="btn primary"
          :disabled="!currentRoot || !canWriteCurrentRoot()"
          :title="!currentRoot ? '请先进入一个共享目录' : (canWriteCurrentRoot() ? '上传文件到当前目录' : '当前共享目录只有只读权限')"
          @click="triggerFileUpload"
        >
          <AppIcon name="upload" :size="18" />
          <span class="btn-label">上传</span>
        </button>
        <button class="btn queue-btn" :class="{ active: uploadState.drawerOpen }" title="上传队列" @click="uploadState.drawerOpen = !uploadState.drawerOpen">
          <AppIcon name="upload" :size="18" />
          <span class="btn-label">队列</span>
          <span v-if="activeTaskCount" class="badge">{{ activeTaskCount }}</span>
        </button>
        <div ref="settingsMenuRef" class="settings-menu">
          <button
            ref="settingsMenuButton"
            type="button"
            class="btn ghost settings-trigger icon-only-mobile"
            title="系统设置"
            aria-haspopup="true"
            :aria-expanded="settingsMenuOpen"
            aria-controls="system-settings-menu"
            @click="toggleSettingsMenu"
            @keydown="handleSettingsTriggerKeydown"
          >
            <AppIcon name="settings" :size="18" />
            <span class="btn-label">系统设置</span>
            <AppIcon name="chevronDown" :size="14" class="settings-chevron" />
          </button>
          <div
            v-if="settingsMenuOpen"
            id="system-settings-menu"
            class="settings-dropdown"
            role="menu"
            aria-label="系统设置"
            @keydown="handleSettingsMenuKeydown"
          >
            <div class="settings-group" role="group" aria-label="文件工具">
              <div class="settings-group-title">文件工具</div>
              <button type="button" class="settings-item" role="menuitem" @click="runSettingsAction(openTrashDialog)">
                <span class="settings-item-icon"><AppIcon name="restore" :size="17" /></span>
                <span class="settings-item-copy">
                  <span class="settings-item-title">回收站</span>
                  <span class="settings-item-desc">还原或永久删除已删除文件</span>
                </span>
              </button>
              <button type="button" class="settings-item" role="menuitem" @click="runSettingsAction(openShareDialog)">
                <span class="settings-item-icon"><AppIcon name="link" :size="17" /></span>
                <span class="settings-item-copy">
                  <span class="settings-item-title">分享链接</span>
                  <span class="settings-item-desc">查看、创建与撤销分享链接</span>
                </span>
              </button>
            </div>
            <div v-if="isAdmin" class="settings-group" role="group" aria-label="系统管理">
              <div class="settings-group-title">系统管理</div>
              <button
                v-if="authState.enabled"
                type="button"
                class="settings-item"
                role="menuitem"
                @click="runSettingsAction(openUserManage)"
              >
                <span class="settings-item-icon"><AppIcon name="server" :size="17" /></span>
                <span class="settings-item-copy">
                  <span class="settings-item-title">用户与权限</span>
                  <span class="settings-item-desc">管理账号、目录权限与访问范围</span>
                </span>
              </button>
              <button type="button" class="settings-item" role="menuitem" @click="runSettingsAction(openStorageDialog)">
                <span class="settings-item-icon"><AppIcon name="storage" :size="17" /></span>
                <span class="settings-item-copy">
                  <span class="settings-item-title">存储概览</span>
                  <span class="settings-item-desc">查看容量占用与文件类型分布</span>
                </span>
              </button>
              <button type="button" class="settings-item" role="menuitem" @click="runSettingsAction(openBackupDialog)">
                <span class="settings-item-icon"><AppIcon name="backup" :size="17" /></span>
                <span class="settings-item-copy">
                  <span class="settings-item-title">数据备份</span>
                  <span class="settings-item-desc">创建、下载与清理元数据库备份</span>
                </span>
              </button>
              <button type="button" class="settings-item" role="menuitem" @click="runSettingsAction(openAuditDialog)">
                <span class="settings-item-icon"><AppIcon name="audit" :size="17" /></span>
                <span class="settings-item-copy">
                  <span class="settings-item-title">审计日志</span>
                  <span class="settings-item-desc">查询登录与文件操作记录</span>
                </span>
              </button>
              <button type="button" class="settings-item" role="menuitem" @click="runSettingsAction(openUpdateDialog)">
                <span class="settings-item-icon"><AppIcon name="download" :size="17" /></span>
                <span class="settings-item-copy">
                  <span class="settings-item-title">客户端更新</span>
                  <span class="settings-item-desc">发布与维护客户端安装包</span>
                </span>
              </button>
            </div>
            <div v-if="authState.enabled && authState.user" class="settings-group" role="group" aria-label="账号与安全">
              <div class="settings-group-title">账号与安全</div>
              <button type="button" class="settings-item" role="menuitem" @click="runSettingsAction(openKeyManage)">
                <span class="settings-item-icon"><AppIcon name="key" :size="17" /></span>
                <span class="settings-item-copy">
                  <span class="settings-item-title">登录密钥</span>
                  <span class="settings-item-desc">管理当前账号的免密登录密钥</span>
                </span>
              </button>
              <button type="button" class="settings-item danger" role="menuitem" @click="runSettingsAction(logout)">
                <span class="settings-item-icon"><AppIcon name="close" :size="17" /></span>
                <span class="settings-item-copy">
                  <span class="settings-item-title">退出登录</span>
                  <span class="settings-item-desc">结束当前登录会话</span>
                </span>
              </button>
            </div>
          </div>
        </div>
        <div v-if="authState.enabled && authState.user" class="account-area">
          <span class="account-chip" :title="`${authState.user.username} · ${authState.user.role === 'ADMIN' ? '管理员' : '普通用户'}`">
            <span class="account-name">{{ authState.user.displayName || authState.user.username }}</span>
            <span v-if="authState.user.role === 'ADMIN'" class="account-role">管理员</span>
          </span>
        </div>
      </div>
    </header>

    <div class="workspace">
      <aside class="sidebar">
        <div class="sidebar-title">根目录</div>
        <div v-if="loadingRoots" class="sidebar-skeleton">
          <div class="skeleton-line"></div>
          <div class="skeleton-line short"></div>
        </div>
        <div v-else-if="!roots.length" class="sidebar-empty">暂无可用共享目录</div>
        <nav v-else class="root-list root-tree" aria-label="根目录与共享目录">
          <button
            class="root-item root-home"
            :class="{ active: !currentRoot }"
            title="根目录 /"
            @click="navigateTo('', '')"
          >
            <AppIcon name="server" :size="18" />
            <span class="root-item-name">/ 根目录</span>
          </button>
          <div class="root-children">
            <button
              v-for="root in roots"
              :key="root.name"
              class="root-item root-child"
              :class="{ active: root.name === currentRoot }"
              :title="root.path || root.name"
              @click="selectRoot(root.name)"
            >
              <AppIcon name="folder" :size="17" />
              <span class="root-item-name">{{ root.name }}</span>
            </button>
          </div>
        </nav>
        <template v-if="favorites.length">
          <div class="sidebar-title">收藏</div>
          <nav class="root-list favorite-list" aria-label="收藏目录">
            <div v-for="fav in favorites" :key="fav.root + ':' + fav.path" class="favorite-row">
              <button class="root-item favorite-open" :title="`${fav.root}:/${fav.path}`" @click="openFavorite(fav)">
                <AppIcon :name="fav.directory ? 'folder' : 'file'" :size="17" />
                <span class="root-item-name">{{ fav.name }}</span>
              </button>
              <button class="icon-action" title="移除收藏" :aria-label="`移除收藏 ${fav.name}`" @click="removeFavorite(fav)">
                <AppIcon name="close" :size="14" />
              </button>
            </div>
          </nav>
        </template>
        <div class="sidebar-hint">
          <strong>提示</strong>
          <p>所有共享目录统一挂在根目录 / 下；根目录本身不能上传或新建文件夹，请先进入具体共享目录。</p>
        </div>
      </aside>

      <main class="content">
        <div class="content-header">
          <div class="path-row">
            <button
              class="btn ghost icon-btn"
              :title="currentRoot && !currentPath ? '返回根目录 /' : '返回上级'"
              :disabled="!currentRoot || loadingInitial"
              @click="goUp"
            >
              <AppIcon name="chevronLeft" :size="18" />
            </button>
            <nav class="breadcrumbs" aria-label="当前路径">
              <template v-for="(crumb, index) in breadcrumbs" :key="crumb.key">
                <button class="crumb" :class="{ current: index === breadcrumbs.length - 1 }" @click="openCrumb(crumb)">
                  {{ crumb.label }}
                </button>
                <span v-if="index < breadcrumbs.length - 1" class="crumb-sep">
                  <AppIcon name="chevronRight" :size="14" />
                </span>
              </template>
            </nav>
          </div>

          <div class="toolbar">
            <span v-if="currentRootReadOnly" class="readonly-badge" title="当前共享目录只读，仅可浏览、搜索和下载">
              <AppIcon name="alert" :size="15" />
              <span>只读目录</span>
            </span>
            <button
              class="btn ghost"
              :disabled="!currentRoot || !canWriteCurrentRoot()"
              :title="!currentRoot ? '请先进入一个共享目录' : (canWriteCurrentRoot() ? '在当前目录新建文件夹' : '当前共享目录只有只读权限')"
              @click="openNewFolder"
            >
              <AppIcon name="folderPlus" :size="17" />
              <span>新建文件夹</span>
            </button>
            <button
              class="btn ghost"
              :disabled="!currentRoot || !canWriteCurrentRoot()"
              :title="!currentRoot ? '请先进入一个共享目录' : (canWriteCurrentRoot() ? '上传文件夹到当前目录' : '当前共享目录只有只读权限')"
              @click="triggerFolderUpload"
            >
              <AppIcon name="folder" :size="17" />
              <span>上传文件夹</span>
            </button>
            <button v-if="isAdmin" class="btn ghost" @click="openRootManage">
              <AppIcon name="server" :size="17" />
              <span>管理目录</span>
            </button>
            <button
              v-if="currentRoot && currentPath"
              class="btn ghost"
              :title="isCurrentDirFavorite ? '取消收藏当前目录' : '收藏当前目录'"
              @click="toggleCurrentFavorite"
            >
              <AppIcon name="star" :size="17" />
              <span>{{ isCurrentDirFavorite ? '已收藏' : '收藏' }}</span>
            </button>
            <button
              v-if="selectMode || selectableEntries.length"
              class="btn ghost"
              :class="{ active: selectMode }"
              :title="selectMode ? '退出多选模式' : '多选批量删除'"
              @click="toggleSelectMode"
            >
              <AppIcon name="check" :size="17" />
              <span>{{ selectMode ? '退出多选' : '多选' }}</span>
            </button>
          </div>
        </div>

        <div class="search-bar">
          <div class="search-input-wrap">
            <AppIcon name="search" :size="17" />
            <input
              v-model="searchInput"
              class="search-input"
              type="search"
              :placeholder="currentRoot ? '输入文件名关键字，回车搜索' : '输入文件名关键字，搜索所有共享目录'"
              aria-label="搜索文件名"
              @keyup.enter="applySearch"
            />
            <button v-if="searchInput" class="search-clear-btn" title="清空关键字" @click="clearSearch">
              <AppIcon name="close" :size="15" />
            </button>
          </div>
          <select
            v-model="scopeInput"
            class="select-control scope-select"
            aria-label="搜索范围"
            :disabled="!currentRoot || !roots.length"
            :title="currentRoot ? '搜索范围' : '根目录下搜索范围为所有共享目录及子目录'"
            @change="applySearch"
          >
            <option value="directory">当前目录</option>
            <option value="subtree">当前目录及子目录</option>
            <option value="all">所有共享目录及子目录</option>
          </select>
          <select
            v-model="fileTypeInput"
            class="select-control type-select"
            aria-label="文件类型筛选"
            :disabled="!currentRoot || !roots.length"
            :title="currentRoot ? '按文件类型筛选' : '请先进入一个共享目录，再按文件类型筛选'"
            @change="applySearch"
          >
            <option v-for="option in FILE_TYPE_OPTIONS" :key="option.value" :value="option.value">{{ option.label }}</option>
          </select>
          <button class="btn primary search-submit" :disabled="!roots.length" @click="applySearch">
            <AppIcon name="search" :size="16" />
            <span>搜索</span>
          </button>
          <div class="sort-controls">
            <span class="sort-label">排序</span>
            <select v-model="sortInput" class="select-control sort-select" aria-label="排序字段" @change="applySearch">
              <option value="name">名称</option>
              <option value="type">文件类型</option>
              <option value="size">大小</option>
              <option value="lastModified">修改时间</option>
            </select>
            <button class="btn ghost order-toggle" :title="orderInput === 'asc' ? '当前升序，点击切换为降序' : '当前降序，点击切换为升序'" @click="toggleOrder">
              <AppIcon :name="orderInput === 'asc' ? 'arrowUp' : 'arrowDown'" :size="15" />
              <span>{{ orderInput === 'asc' ? '升序' : '降序' }}</span>
            </button>
            <div class="view-toggle" role="group" aria-label="显示方式">
              <button
                class="view-toggle-btn"
                :class="{ active: viewMode === 'list' }"
                :aria-pressed="viewMode === 'list'"
                title="列表视图"
                aria-label="列表视图"
                @click="setViewMode('list')"
              >
                <AppIcon name="list" :size="17" />
              </button>
              <button
                class="view-toggle-btn"
                :class="{ active: viewMode === 'grid' }"
                :aria-pressed="viewMode === 'grid'"
                title="卡片视图"
                aria-label="卡片视图"
                @click="setViewMode('grid')"
              >
                <AppIcon name="grid" :size="17" />
              </button>
            </div>
          </div>
        </div>

        <div v-if="isFilteredView" class="result-summary">
          <span v-if="loadingInitial">正在搜索/加载…</span>
          <span v-else>{{ resultSummaryText }}</span>
          <button v-if="!loadingInitial" class="link-btn" @click="clearSearch">清除筛选</button>
        </div>

        <div v-if="selectMode" class="selection-bar">
          <label class="selection-all">
            <input
              type="checkbox"
              class="entry-checkbox"
              :checked="allSelectableSelected"
              :indeterminate.prop="someSelectableSelected"
              :disabled="!selectableEntries.length"
              @change="toggleSelectAll"
            />
            <span>全选（{{ selectableEntries.length }} 项可删除）</span>
          </label>
          <span class="selection-count">已选 {{ selectedEntries.length }} 项</span>
          <div class="selection-actions">
            <button class="btn ghost" @click="toggleSelectMode">退出多选</button>
            <button class="btn ghost" :disabled="!selectedEntries.length" title="把所选项目移动到其它目录" @click="openMoveCopy('move')">
              <span>移动</span>
            </button>
            <button class="btn ghost" :disabled="!selectedEntries.length" title="把所选项目复制到其它目录" @click="openMoveCopy('copy')">
              <span>复制</span>
            </button>
            <button class="btn ghost" :disabled="!selectedEntries.length || archiveBusy" title="把所选文件/目录打包为 ZIP 下载" @click="downloadSelectedArchive">
              <AppIcon name="archive" :size="16" />
              <span>{{ archiveBusy ? '打包中…' : '打包下载' }}</span>
            </button>
            <button class="btn danger" :disabled="!selectedEntries.length || batchDeleting" @click="askBatchDelete">
              <AppIcon name="trash" :size="16" />
              <span>删除所选</span>
            </button>
          </div>
        </div>

        <div
          class="file-area"
          :class="{ dragging }"
          @dragenter.prevent="dragging = true"
          @dragover.prevent="dragging = true"
          @dragleave.prevent="dragging = false"
          @drop.prevent="handleDrop"
        >
          <div v-if="dragging" class="drop-hint">
            <div class="drop-hint-inner">
              <AppIcon name="upload" :size="28" />
              <strong>松开鼠标上传到当前目录</strong>
            </div>
          </div>

          <div v-if="errorMessage" class="error-state">
            <AppIcon name="alert" :size="26" />
            <div>
              <strong>加载失败</strong>
              <p>{{ errorMessage }}</p>
            </div>
            <button class="btn ghost" @click="retryLoad">重试</button>
          </div>

          <div v-else ref="scrollContainer" class="file-scroll" :class="{ 'select-mode': selectMode }" @scroll.passive="onScroll">
            <div v-if="!loadingInitial && entries.length && viewMode === 'list'" ref="listHead" class="file-list-head">
              <div v-if="selectMode" class="cell-check">
                <input
                  type="checkbox"
                  class="entry-checkbox"
                  :checked="allSelectableSelected"
                  :indeterminate.prop="someSelectableSelected"
                  :disabled="!selectableEntries.length"
                  aria-label="全选"
                  @change="toggleSelectAll"
                />
              </div>
              <div class="cell-icon"></div>
              <div class="cell-name">名称</div>
              <div class="cell-type">类型</div>
              <div class="cell-size">大小</div>
              <div class="cell-time">修改时间</div>
              <div class="cell-actions"></div>
            </div>

            <template v-if="loadingInitial">
              <div
                v-if="viewMode === 'grid'"
                class="grid-skeleton"
                :style="{
                  gridTemplateColumns: `repeat(${gridLayout.columns}, minmax(0, 1fr))`,
                  padding: `${gridLayout.paddingTop}px ${gridLayout.paddingX}px ${gridLayout.paddingBottom}px`,
                  gap: `${gridLayout.gap}px`
                }"
              >
                <div v-for="n in 8" :key="n" class="skeleton-card">
                  <div class="skeleton-box card-preview-skeleton" :style="{ height: gridLayout.previewHeight + 'px' }"></div>
                  <div class="skeleton-line"></div>
                  <div class="skeleton-line short"></div>
                </div>
              </div>
              <template v-else>
                <div v-for="n in 6" :key="n" class="skeleton-row">
                  <div class="skeleton-box icon"></div>
                  <div class="skeleton-line"></div>
                  <div class="skeleton-line short"></div>
                  <div class="skeleton-line short"></div>
                </div>
              </template>
            </template>

            <template v-else-if="entries.length">
              <div v-if="viewMode === 'grid'" class="virtual-grid" :style="{ height: gridLayout.contentHeight + 'px' }">
                <article
                  v-for="card in visibleCards"
                  :key="card.key"
                  class="file-card virtual-card"
                  :class="{ 'is-dir': card.entry.type === 'directory', 'is-file': card.entry.type === 'file', selected: isSelected(card.entry) }"
                  :style="card.style"
                  :tabindex="card.entry.type === 'directory' || selectMode ? 0 : -1"
                  @click="handleEntryClick(card.entry)"
                  @keyup.enter="handleEntryClick(card.entry)"
                >
                  <div class="card-preview" :class="card.entry.type" :style="{ height: gridLayout.previewHeight + 'px' }">
                    <label v-if="selectMode && !card.entry.isVirtualRootEntry" class="card-check" @click.stop>
                      <input
                        type="checkbox"
                        class="entry-checkbox"
                        :checked="isSelected(card.entry)"
                        :disabled="!canSelectEntry(card.entry)"
                        :aria-label="`选择 ${card.entry.name}`"
                        @change="toggleSelect(card.entry)"
                      />
                    </label>
                    <FileThumbnail
                      v-if="card.entry.type !== 'directory' || (folderThumbnailsEnabled && !card.entry.isVirtualRootEntry)"
                      :entry="card.entry"
                      :root="entryRoot(card.entry)"
                      :size="256"
                      :icon-size="38"
                      :folder-enabled="folderThumbnailsEnabled"
                      :revision="thumbnailRevision(card.entry)"
                    />
                    <AppIcon v-else name="folder" :size="44" />
                    <div v-if="!card.entry.isVirtualRootEntry && !selectMode" class="card-actions" @click.stop @keyup.enter.stop>
                      <button
                        v-if="viewportWidth > 900 && canRoot(entryRoot(card.entry), 'WRITE')"
                        class="card-action-btn"
                        :title="`重命名 ${card.entry.name}`"
                        :aria-label="`重命名 ${card.entry.name}`"
                        @click="openRenameDialog(card.entry)"
                      >
                        <AppIcon name="edit" :size="16" />
                      </button>
                      <button
                        v-if="viewportWidth > 900 && isExtractableEntry(card.entry) && canRoot(entryRoot(card.entry), 'WRITE')"
                        class="card-action-btn"
                        :title="`解压 ${card.entry.name}`"
                        :aria-label="`解压 ${card.entry.name}`"
                        @click="openExtractDialog(card.entry)"
                      >
                        <AppIcon name="archive" :size="16" />
                      </button>
                      <button
                        v-if="viewportWidth > 900 && card.entry.type === 'file'"
                        class="card-action-btn"
                        :title="`分享 ${card.entry.name}`"
                        :aria-label="`分享 ${card.entry.name}`"
                        @click="openShareDialog(card.entry)"
                      >
                        <AppIcon name="link" :size="16" />
                      </button>
                      <button
                        v-if="isVideoEntry(card.entry) && canRoot(entryRoot(card.entry), 'WRITE')"
                        class="card-action-btn"
                        :title="`调整视频封面 ${card.entry.name}`"
                        :aria-label="`调整视频封面 ${card.entry.name}`"
                        @click="openCoverDialog(card.entry)"
                      >
                        <AppIcon name="image" :size="16" />
                      </button>
                      <button
                        v-if="card.entry.type === 'file'"
                        class="card-action-btn"
                        :title="`下载 ${card.entry.name}`"
                        :aria-label="`下载 ${card.entry.name}`"
                        @click="downloadEntry(card.entry)"
                      >
                        <AppIcon name="download" :size="16" />
                      </button>
                      <button
                        v-if="canDeleteEntry(card.entry)"
                        class="card-action-btn danger"
                        :title="`删除 ${card.entry.name}`"
                        :aria-label="`删除 ${card.entry.name}`"
                        @click="askDelete(card.entry)"
                      >
                        <AppIcon name="trash" :size="16" />
                      </button>
                    </div>
                  </div>
                  <div class="card-name" :title="card.entry.name">{{ card.entry.name }}</div>
                  <div class="card-meta" :title="mobileEntryMeta(card.entry)">{{ mobileEntryMeta(card.entry) }}</div>
                </article>
              </div>

              <div v-else class="virtual-spacer" :style="{ height: virtualHeight + 'px' }">
                <div
                  v-for="row in visibleRows"
                  :key="row.key"
                  class="file-row virtual-row"
                  :class="{ 'is-dir': row.entry.type === 'directory', 'is-file': row.entry.type === 'file', selected: isSelected(row.entry) }"
                  :style="row.style"
                  :tabindex="row.entry.type === 'directory' || selectMode ? 0 : -1"
                  @click="handleEntryClick(row.entry)"
                  @keyup.enter="handleEntryClick(row.entry)"
                >
                  <div v-if="selectMode" class="cell-check">
                    <input
                      type="checkbox"
                      class="entry-checkbox"
                      :checked="isSelected(row.entry)"
                      :disabled="!canSelectEntry(row.entry)"
                      :aria-label="`选择 ${row.entry.name}`"
                      @click.stop
                      @change="toggleSelect(row.entry)"
                    />
                  </div>
                  <div class="cell-icon" :class="row.entry.type">
                    <FileThumbnail
                      v-if="row.entry.type !== 'directory' || (folderThumbnailsEnabled && !row.entry.isVirtualRootEntry)"
                      :entry="row.entry"
                      :root="entryRoot(row.entry)"
                      :size="160"
                      :folder-enabled="folderThumbnailsEnabled"
                      :revision="thumbnailRevision(row.entry)"
                    />
                    <AppIcon
                      v-else
                      name="folder"
                      :size="22"
                    />
                  </div>
                  <div class="cell-name">
                    <div class="name-text" :title="row.entry.name">{{ row.entry.name }}</div>
                    <div v-if="isSearchMode" class="search-path" :title="entryLocation(row.entry)">
                      {{ entryLocation(row.entry) }}
                    </div>
                    <div class="mobile-meta" :class="{ 'search-meta': isSearchMode }" :title="mobileEntryMeta(row.entry)">
                      {{ mobileEntryMeta(row.entry) }}
                    </div>
                  </div>
                  <div class="cell-type" :title="fileTypeLabel(row.entry)">{{ fileTypeLabel(row.entry) }}</div>
                  <div class="cell-size">{{ row.entry.type === 'directory' ? '—' : formatBytes(row.entry.size) }}</div>
                  <div class="cell-time">{{ formatTime(row.entry.lastModified) }}</div>
                  <div v-if="!row.entry.isVirtualRootEntry && !selectMode" class="cell-actions" @click.stop>
                    <button
                      v-if="canRoot(entryRoot(row.entry), 'WRITE')"
                      class="icon-action"
                      title="重命名"
                      :aria-label="`重命名 ${row.entry.name}`"
                      @click="openRenameDialog(row.entry)"
                    >
                      <AppIcon name="edit" :size="17" />
                    </button>
                    <button
                      v-if="isExtractableEntry(row.entry) && canRoot(entryRoot(row.entry), 'WRITE')"
                      class="icon-action"
                      title="解压"
                      :aria-label="`解压 ${row.entry.name}`"
                      @click="openExtractDialog(row.entry)"
                    >
                      <AppIcon name="archive" :size="17" />
                    </button>
                    <button
                      v-if="row.entry.type === 'file'"
                      class="icon-action"
                      title="分享"
                      :aria-label="`分享 ${row.entry.name}`"
                      @click="openShareDialog(row.entry)"
                    >
                      <AppIcon name="link" :size="17" />
                    </button>
                    <button
                      v-if="isVideoEntry(row.entry) && canRoot(entryRoot(row.entry), 'WRITE')"
                      class="icon-action"
                      title="调整视频封面"
                      :aria-label="`调整视频封面 ${row.entry.name}`"
                      @click="openCoverDialog(row.entry)"
                    >
                      <AppIcon name="image" :size="18" />
                    </button>
                    <button
                      v-if="row.entry.type === 'file'"
                      class="icon-action"
                      title="下载"
                      @click="downloadEntry(row.entry)"
                    >
                      <AppIcon name="download" :size="18" />
                    </button>
                    <button v-if="canDeleteEntry(row.entry)" class="icon-action danger" title="删除" @click="askDelete(row.entry)">
                      <AppIcon name="trash" :size="18" />
                    </button>
                  </div>
                </div>
              </div>

              <div class="list-footer">
                <template v-if="loadingMore">
                  <span class="load-spinner"></span>
                  <span>正在加载更多（已加载 {{ entries.length }} / {{ total }}）…</span>
                </template>
                <template v-else-if="loadMoreError">
                  <span class="load-error">{{ loadMoreError }}</span>
                  <button class="link-btn" @click="retryLoadMore">重试</button>
                </template>
                <template v-else-if="hasMore">
                  <button class="link-btn" @click="loadMore">加载更多（已加载 {{ entries.length }} / {{ total }}）</button>
                </template>
                <span v-else>已全部加载 · 共 {{ total }} 项</span>
              </div>
            </template>

            <div v-else class="empty-state">
              <div class="empty-icon">
                <AppIcon :name="isFilteredView ? 'search' : 'folder'" :size="34" />
              </div>
              <strong>{{ isFilteredView ? '没有找到匹配的文件' : '这个文件夹是空的' }}</strong>
              <p v-if="isFilteredView">可以尝试更换关键字或文件类型，或把搜索范围扩大为当前目录及子目录 / 所有共享目录及子目录。</p>
              <p v-else>点击上方“上传”或把文件拖到这里，上传到当前目录。</p>
              <button v-if="isFilteredView" class="btn ghost" @click="clearSearch">
                <AppIcon name="close" :size="17" />
                <span>清除筛选</span>
              </button>
              <button v-else class="btn primary" :disabled="!currentRoot || !canWriteCurrentRoot()" @click="triggerFileUpload">
                <AppIcon name="upload" :size="17" />
                <span>上传文件</span>
              </button>
            </div>
          </div>
        </div>
      </main>
    </div>

    <footer class="app-footer" :title="serverVersionTitle">
      <span>FileHub</span>
      <span class="version-dot" aria-hidden="true">·</span>
      <span>{{ serverVersionText }}</span>
    </footer>

    <input ref="fileInput" class="visually-hidden" type="file" multiple @change="onFilesPicked" />
    <input ref="folderInput" class="visually-hidden" type="file" webkitdirectory directory multiple @change="onFolderPicked" />

    <transition name="fade">
      <div v-if="uploadState.drawerOpen" class="drawer-backdrop" @click="closeDrawer"></div>
    </transition>

    <aside class="upload-drawer" :class="{ open: uploadState.drawerOpen }" aria-label="上传队列">
      <div class="drawer-head">
        <div>
          <h2>上传队列</h2>
          <span v-if="uploadState.tasks.length">{{ uploadState.tasks.length }} 个任务</span>
          <span v-else>暂无任务</span>
        </div>
        <button class="icon-btn" title="关闭" @click="closeDrawer">
          <AppIcon name="close" :size="20" />
        </button>
      </div>

      <div class="drawer-body">
        <div v-if="!uploadState.tasks.length" class="drawer-empty">
          <div class="empty-icon">
            <AppIcon name="upload" :size="28" />
          </div>
          <strong>还没有上传任务</strong>
          <p>选择文件或文件夹后，上传进度会显示在这里。支持大文件分片、暂停和断点续传。</p>
          <button class="btn primary" :disabled="!currentRoot || !canWriteCurrentRoot()" @click="triggerFileUpload">
            <AppIcon name="upload" :size="17" />
            <span>选择文件</span>
          </button>
        </div>

        <div v-for="task in uploadState.tasks" :key="task.id" class="task-card" :class="task.status">
          <div class="task-head">
            <div class="task-title" :title="task.fileName">
              <AppIcon :name="task.status === 'done' ? 'check' : 'file'" :size="17" />
              <span class="task-name">{{ task.fileName }}</span>
            </div>
            <span class="status-pill" :class="task.status">{{ taskStatusLabel(task) }}</span>
          </div>
          <div class="task-location" :title="taskLocation(task)">{{ taskLocation(task) }}</div>
          <div class="progress-track">
            <div class="progress-bar" :class="{ done: task.status === 'done', error: task.status === 'error' }" :style="{ width: taskPercent(task) + '%' }"></div>
          </div>
          <div class="task-meta">
            <span>{{ formatBytes(task.uploadedBytes) }} / {{ formatBytes(task.size) }} · {{ taskPercent(task).toFixed(0) }}%</span>
            <span v-if="task.status === 'uploading' && task.speed > 0">{{ formatBytes(task.speed) }}/s</span>
          </div>
          <div v-if="task.error" class="task-error">{{ task.error }}</div>
          <div class="task-actions">
            <button v-if="task.status === 'uploading'" class="btn tiny" @click="pauseTask(task)">
              <AppIcon name="pause" :size="14" /><span>暂停</span>
            </button>
            <button v-if="task.status === 'paused'" class="btn tiny primary" @click="resumeTask(task)">
              <AppIcon name="play" :size="14" /><span>继续</span>
            </button>
            <button v-if="task.status === 'error'" class="btn tiny primary" @click="retryTask(task)">
              <AppIcon name="refresh" :size="14" /><span>重试</span>
            </button>
            <button v-if="task.status === 'error' && task.errorStatus === 409" class="btn tiny warning" @click="overwriteTask(task)">
              <AppIcon name="upload" :size="14" /><span>覆盖并重试</span>
            </button>
            <button v-if="task.status === 'needs-file'" class="btn tiny primary" @click="pickFileForTask(task)">
              <AppIcon name="file" :size="14" /><span>选择文件续传</span>
            </button>
            <button v-if="task.status === 'done'" class="btn tiny" @click="removeTask(task)">移除</button>
            <button v-if="task.status !== 'done' && task.status !== 'finalizing'" class="btn tiny danger" @click="cancelTask(task)">取消</button>
          </div>
        </div>
      </div>

      <div v-if="doneTaskCount" class="drawer-foot">
        <button class="btn ghost" @click="clearCompleted">清除已完成 ({{ doneTaskCount }})</button>
      </div>
    </aside>

    <div v-if="newFolderModal" class="modal-backdrop" @click.self="closeNewFolder">
      <div class="modal-card" role="dialog" aria-modal="true" aria-label="新建文件夹">
        <div class="modal-head">
          <h3>新建文件夹</h3>
          <button class="icon-btn" title="关闭" @click="closeNewFolder"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body">
          <label for="folder-name-input">文件夹名称</label>
          <input
            id="folder-name-input"
            v-model="newFolderName"
            class="text-input"
            type="text"
            maxlength="120"
            placeholder="例如：2026-报告"
            autocomplete="off"
            autofocus
            @keyup.enter="createFolder"
          />
          <p class="form-hint">创建位置：{{ currentRoot }}:/{{ currentPath }}</p>
          <p v-if="newFolderError" class="form-error">{{ newFolderError }}</p>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="creatingFolder" @click="closeNewFolder">取消</button>
          <button class="btn primary" :disabled="creatingFolder" @click="createFolder">
            {{ creatingFolder ? '创建中…' : '创建' }}
          </button>
        </div>
      </div>
    </div>

    <div v-if="rootManageModal" class="modal-backdrop" @click.self="closeRootManage">
      <div class="modal-card root-manage-modal" role="dialog" aria-modal="true" aria-labelledby="root-manage-title">
        <div class="modal-head root-manage-head">
          <div>
            <h3 id="root-manage-title">管理共享目录</h3>
            <p class="root-manage-subtitle">application.yml 中的静态目录只读；动态目录可在此维护。</p>
          </div>
          <button class="icon-btn" title="关闭" :disabled="savingRoot || deletingRoot" @click="closeRootManage">
            <AppIcon name="close" :size="18" />
          </button>
        </div>
        <div class="modal-body root-manage-body">
          <div v-if="rootManagementError" class="root-manage-error">
            <div class="error-inline">
              <AppIcon name="alert" :size="20" />
              <span>{{ rootManagementError }}</span>
            </div>
            <button class="btn ghost tiny" @click="loadRootManagement">重试</button>
          </div>
          <div v-else-if="loadingRootManagement" class="root-manage-loading">
            <span class="load-spinner"></span>
            <span>正在加载共享目录…</span>
          </div>
          <template v-else>
            <div v-if="!rootOptions.dynamicEnabled" class="root-manage-notice">
              <strong>动态共享目录未启用</strong>
              <p>当前仅展示 application.yml 中配置的静态目录。需要页面增删改目录时，请在配置中设置 file-hub.dynamic-roots.enabled=true 后重启服务。</p>
            </div>
            <p v-if="rootOptions.dynamicRootsFile" class="form-hint root-file-hint">
              动态配置文件：<span>{{ rootOptions.dynamicRootsFile }}</span>
            </p>
            <div v-if="!managedRoots.length" class="root-manage-empty">暂无共享目录</div>
            <div v-else class="root-manage-list">
              <div v-for="root in managedRoots" :key="root.name" class="root-manage-item" :class="{ readonly: !root.editable }">
                <div class="root-manage-main">
                  <div class="root-manage-title">
                    <strong>{{ root.name }}</strong>
                    <span class="root-source-tag" :class="root.source">{{ root.source === 'dynamic' ? '动态' : '静态' }}</span>
                    <span v-if="!root.editable" class="root-readonly-tag">只读</span>
                  </div>
                  <div class="root-manage-path" :title="root.path">{{ root.path }}</div>
                  <div class="root-manage-meta">缺失策略：{{ missingPolicyLabel(root.missingPolicy) }}</div>
                </div>
                <div v-if="root.editable && rootOptions.dynamicEnabled" class="root-manage-actions">
                  <button class="btn tiny ghost" :disabled="savingRoot || deletingRoot" @click="startEditRoot(root)">编辑</button>
                  <button class="btn tiny danger" :disabled="savingRoot || deletingRoot" @click="askDeleteRoot(root)">删除</button>
                </div>
              </div>
            </div>

            <button
              v-if="rootOptions.dynamicEnabled && !rootFormVisible && !pendingRootDelete"
              class="btn primary root-add-btn"
              :disabled="savingRoot || deletingRoot"
              @click="startAddRoot"
            >
              <AppIcon name="plus" :size="16" />
              <span>新增共享目录</span>
            </button>

            <div v-if="rootFormVisible" class="root-form-card">
              <h4>{{ editingRootName ? '编辑共享目录' : '新增共享目录' }}</h4>
              <label for="root-name-input">目录名称</label>
              <input
                id="root-name-input"
                ref="rootNameInput"
                v-model="rootForm.name"
                class="text-input"
                type="text"
                maxlength="64"
                placeholder="例如：media（名称作为映射标识，创建后不可修改）"
                :disabled="Boolean(editingRootName) || savingRoot"
                autocomplete="off"
                @keyup.enter="saveRoot"
              />
              <label for="root-path-input">目录路径</label>
              <input
                id="root-path-input"
                ref="rootPathInput"
                v-model="rootForm.path"
                class="text-input"
                type="text"
                placeholder="服务器上的目录路径，例如 /data/media 或 D:\data\media"
                :disabled="savingRoot"
                autocomplete="off"
                @keyup.enter="saveRoot"
              />
              <label for="root-policy-select">目录不存在时</label>
              <select
                id="root-policy-select"
                v-model="rootForm.missingPolicy"
                class="text-input root-policy-select"
                :disabled="savingRoot"
              >
                <option value="fail">阻止启动 / 拒绝保存（fail）</option>
                <option value="create">自动创建目录（create）</option>
                <option value="ignore">忽略缺失目录（ignore）</option>
              </select>
              <p v-if="rootForm.missingPolicy === 'ignore'" class="form-hint">
                新增或修改时目录必须已经存在，否则无法立即生效；服务启动时缺失则跳过该目录。
              </p>
              <p v-else-if="rootForm.missingPolicy === 'create'" class="form-hint">目录不存在时会自动创建，新增或修改后立即生效。</p>
              <p v-else class="form-hint">目录不存在时拒绝新增/修改，服务启动时也会阻止启动。</p>
              <p v-if="editingRootName" class="root-form-warning">
                保存后该目录的旧下载短链会立即失效，未完成的上传任务会报错并清理临时文件；目录内的业务文件不受影响。
              </p>
              <p v-if="rootFormError" class="form-error">{{ rootFormError }}</p>
              <div class="root-form-actions">
                <button class="btn ghost" :disabled="savingRoot" @click="cancelRootForm">取消</button>
                <button class="btn primary" :disabled="savingRoot" @click="saveRoot">
                  {{ savingRoot ? '保存中…' : '保存' }}
                </button>
              </div>
            </div>

            <div v-if="pendingRootDelete" class="root-delete-panel">
              <div class="root-delete-head">
                <span class="danger-icon small"><AppIcon name="trash" :size="18" /></span>
                <div>
                  <strong>确认删除「{{ pendingRootDelete.name }}」？</strong>
                  <p>旧下载短链会立即失效并删除映射，未完成的上传任务会报错并清理该目录下的上传临时文件；目录内的业务文件不会被删除。</p>
                </div>
              </div>
              <p class="form-hint">目录路径：{{ pendingRootDelete.path }}</p>
              <p v-if="rootDeleteError" class="form-error">{{ rootDeleteError }}</p>
              <div class="root-form-actions">
                <button class="btn ghost" :disabled="deletingRoot" @click="cancelDeleteRoot">取消</button>
                <button class="btn danger" :disabled="deletingRoot" @click="confirmDeleteRoot">
                  {{ deletingRoot ? '删除中…' : '确认删除' }}
                </button>
              </div>
            </div>
          </template>
        </div>
      </div>
    </div>

    <div v-if="userManageModal" class="modal-backdrop" @click.self="closeUserManage">
      <div class="modal-card user-manage-modal" role="dialog" aria-modal="true" aria-labelledby="user-manage-title">
        <div class="modal-head root-manage-head">
          <div>
            <h3 id="user-manage-title">用户与权限</h3>
            <p class="root-manage-subtitle">普通用户需明确分配共享目录的 READ（浏览/下载）、WRITE（上传/新建/封面）、DELETE（删除）权限；管理员默认拥有全部权限。</p>
          </div>
          <button class="icon-btn" title="关闭" :disabled="creatingUser || permissionEditor.saving || passwordEditor.saving" @click="closeUserManage">
            <AppIcon name="close" :size="18" />
          </button>
        </div>
        <div class="modal-body root-manage-body">
          <div v-if="userManageError" class="root-manage-error">
            <div class="error-inline">
              <AppIcon name="alert" :size="20" />
              <span>{{ userManageError }}</span>
            </div>
            <button class="btn ghost tiny" @click="loadUsersAndRoots">重试</button>
          </div>
          <div v-else-if="loadingUsers && !users.length" class="root-manage-loading">
            <span class="load-spinner"></span>
            <span>正在加载用户…</span>
          </div>
          <template v-else>
            <div class="user-manage-top">
              <span class="user-count">共 {{ users.length }} 个用户</span>
              <button v-if="!userFormVisible" class="btn primary tiny" :disabled="creatingUser" @click="startAddUser">
                <AppIcon name="plus" :size="15" />
                <span>新增用户</span>
              </button>
            </div>

            <div v-if="userFormVisible" class="root-form-card user-form-card">
              <h4>新增用户</h4>
              <div class="user-form-grid">
                <div>
                  <label for="new-user-username">用户名</label>
                  <input id="new-user-username" v-model="userForm.username" class="text-input" type="text" maxlength="64" placeholder="登录用户名，例如 zhangsan" autocomplete="off" :disabled="creatingUser" />
                </div>
                <div>
                  <label for="new-user-display">显示名称</label>
                  <input id="new-user-display" v-model="userForm.displayName" class="text-input" type="text" maxlength="64" placeholder="可选，默认同用户名" autocomplete="off" :disabled="creatingUser" />
                </div>
                <div>
                  <label for="new-user-password">初始密码</label>
                  <input id="new-user-password" v-model="userForm.password" class="text-input" type="password" maxlength="128" placeholder="至少 4 位" autocomplete="new-password" :disabled="creatingUser" />
                </div>
                <div>
                  <label for="new-user-role">角色</label>
                  <select id="new-user-role" v-model="userForm.role" class="text-input root-policy-select" :disabled="creatingUser">
                    <option value="USER">普通用户（按目录授权）</option>
                    <option value="ADMIN">管理员（全部权限）</option>
                  </select>
                </div>
              </div>
              <p class="form-hint">创建普通用户后，点击该用户的“权限”按钮分配共享目录的 READ / WRITE / DELETE 权限。</p>
              <p v-if="userFormError" class="form-error">{{ userFormError }}</p>
              <div class="root-form-actions">
                <button class="btn ghost" :disabled="creatingUser" @click="userFormVisible = false">取消</button>
                <button class="btn primary" :disabled="creatingUser" @click="saveUser">{{ creatingUser ? '创建中…' : '创建用户' }}</button>
              </div>
            </div>

            <div class="user-list">
              <div v-for="user in users" :key="user.id" class="user-item" :class="{ disabled: !user.enabled, self: user.id === authState.user?.id }">
                <div class="user-item-main">
                  <div class="user-item-title">
                    <span class="user-avatar">{{ (user.displayName || user.username || '?').slice(0, 1).toUpperCase() }}</span>
                    <div>
                      <strong>{{ user.displayName || user.username }}</strong>
                      <span class="user-username">@{{ user.username }}</span>
                      <span class="role-tag" :class="{ admin: user.role === 'ADMIN' }">{{ user.role === 'ADMIN' ? '管理员' : '普通用户' }}</span>
                      <span v-if="user.id === authState.user?.id" class="self-tag">当前登录</span>
                      <span v-if="!user.enabled" class="disabled-tag">已禁用</span>
                    </div>
                  </div>
                  <div class="user-perm-summary" :title="userPermissionSummary(user)">{{ userPermissionSummary(user) }}</div>
                  <div v-if="user.lastLoginAt" class="user-login-meta">最近登录：{{ formatTime(user.lastLoginAt) }}</div>
                </div>
                <div class="user-item-actions">
                  <button v-if="user.role !== 'ADMIN'" class="btn tiny ghost" :disabled="permissionEditor.saving" @click="openPermissionEditor(user)">权限</button>
                  <button class="btn tiny ghost" :disabled="passwordEditor.saving" @click="openPasswordEditor(user)">重置密码</button>
                  <button
                    class="btn tiny ghost"
                    :disabled="clearingKeysUserId === user.id || passwordEditor.saving"
                    title="清除该用户绑定的全部登录密钥"
                    @click="clearUserKeys(user)"
                  >{{ clearingKeysUserId === user.id ? '清除中…' : '清除密钥' }}</button>
                  <button
                    class="btn tiny ghost"
                    :disabled="user.id === authState.user?.id"
                    :title="user.id === authState.user?.id ? '不能禁用当前登录用户' : ''"
                    @click="toggleUserEnabled(user)"
                  >{{ user.enabled ? '禁用' : '启用' }}</button>
                  <button
                    class="btn tiny danger"
                    :disabled="user.id === authState.user?.id"
                    :title="user.id === authState.user?.id ? '不能删除当前登录用户' : ''"
                    @click="removeUser(user)"
                  >删除</button>
                </div>
              </div>
            </div>

            <div v-if="permissionEditor.visible" class="root-form-card permission-editor-card">
              <h4>设置「{{ permissionEditor.username }}」的共享目录权限</h4>
              <div v-if="!userManageRoots.length" class="root-manage-empty">暂无可分配的共享目录</div>
              <div v-else class="permission-matrix">
                <div v-for="root in userManageRoots" :key="root.name" class="permission-row">
                  <div class="permission-root">
                    <strong>{{ root.name }}</strong>
                    <span v-if="root.path" class="permission-path" :title="root.path">{{ root.path }}</span>
                  </div>
                  <div class="permission-checks">
                    <label class="perm-check">
                      <input type="checkbox" :checked="permissionValue(root.name, 'READ')" :disabled="permissionEditor.saving" @change="togglePermissionValue(root.name, 'READ', $event.target.checked)" />
                      <span>READ 浏览/下载</span>
                    </label>
                    <label class="perm-check">
                      <input type="checkbox" :checked="permissionValue(root.name, 'WRITE')" :disabled="permissionEditor.saving" @change="togglePermissionValue(root.name, 'WRITE', $event.target.checked)" />
                      <span>WRITE 上传/新建/封面</span>
                    </label>
                    <label class="perm-check">
                      <input type="checkbox" :checked="permissionValue(root.name, 'DELETE')" :disabled="permissionEditor.saving" @change="togglePermissionValue(root.name, 'DELETE', $event.target.checked)" />
                      <span>DELETE 删除</span>
                    </label>
                  </div>
                </div>
              </div>
              <p class="form-hint">勾选 WRITE 或 DELETE 时建议同时勾选 READ，否则对方无法在页面中看到该目录。</p>
              <div class="path-perm-head">
                <strong>子目录规则（可选）</strong>
                <button class="btn tiny ghost" :disabled="permissionEditor.saving || !userManageRoots.length" @click="addPathRule">+ 添加规则</button>
              </div>
              <p class="form-hint">子目录规则按最长路径前缀匹配，覆盖上面的共享目录权限（例如根目录只读、docs/公开资料 可写，或对某子目录不勾选任何权限表示禁止访问）；包含受限子目录的目录不能被整体删除/重命名/移动。</p>
              <div v-if="permissionEditor.pathRules.length" class="path-perm-list">
                <div v-for="(rule, index) in permissionEditor.pathRules" :key="index" class="path-perm-row">
                  <select v-model="rule.root" class="text-input path-rule-root" :disabled="permissionEditor.saving">
                    <option v-for="root in userManageRoots" :key="root.name" :value="root.name">{{ root.name }}</option>
                  </select>
                  <input v-model="rule.path" class="text-input path-rule-path" type="text" placeholder="相对路径，例如 docs/公开资料" :disabled="permissionEditor.saving" />
                  <label class="perm-check">
                    <input type="checkbox" :checked="pathRuleValue(rule, 'READ')" :disabled="permissionEditor.saving" @change="togglePathRuleValue(rule, 'READ', $event.target.checked)" />
                    <span>READ</span>
                  </label>
                  <label class="perm-check">
                    <input type="checkbox" :checked="pathRuleValue(rule, 'WRITE')" :disabled="permissionEditor.saving" @change="togglePathRuleValue(rule, 'WRITE', $event.target.checked)" />
                    <span>WRITE</span>
                  </label>
                  <label class="perm-check">
                    <input type="checkbox" :checked="pathRuleValue(rule, 'DELETE')" :disabled="permissionEditor.saving" @change="togglePathRuleValue(rule, 'DELETE', $event.target.checked)" />
                    <span>DELETE</span>
                  </label>
                  <button class="btn tiny danger" :disabled="permissionEditor.saving" @click="removePathRule(index)">移除</button>
                </div>
              </div>
              <p v-if="permissionEditor.error" class="form-error">{{ permissionEditor.error }}</p>
              <div class="root-form-actions">
                <button class="btn ghost" :disabled="permissionEditor.saving" @click="permissionEditor.visible = false">取消</button>
                <button class="btn primary" :disabled="permissionEditor.saving" @click="savePermissionEditor">{{ permissionEditor.saving ? '保存中…' : '保存权限' }}</button>
              </div>
            </div>

            <div v-if="passwordEditor.visible" class="root-form-card">
              <h4>重置「{{ passwordEditor.username }}」的密码</h4>
              <label for="reset-password-input">新密码</label>
              <input id="reset-password-input" v-model="passwordEditor.password" class="text-input" type="password" maxlength="128" placeholder="至少 4 位" autocomplete="new-password" :disabled="passwordEditor.saving" @keyup.enter="savePasswordEditor" />
              <p class="form-hint">重置密码后，该用户已经登录的会话会立即失效。</p>
              <p v-if="passwordEditor.error" class="form-error">{{ passwordEditor.error }}</p>
              <div class="root-form-actions">
                <button class="btn ghost" :disabled="passwordEditor.saving" @click="passwordEditor.visible = false">取消</button>
                <button class="btn primary" :disabled="passwordEditor.saving" @click="savePasswordEditor">{{ passwordEditor.saving ? '保存中…' : '确认重置' }}</button>
              </div>
            </div>
          </template>
        </div>
      </div>
    </div>

    <div v-if="keyManageModal" class="modal-backdrop" @click.self="closeKeyManage">
      <div class="modal-card key-manage-modal" role="dialog" aria-modal="true" aria-labelledby="key-manage-title">
        <div class="modal-head">
          <div>
            <h3 id="key-manage-title">登录密钥</h3>
            <p class="root-manage-subtitle">桌面端或安卓端可生成 ECDSA P-256 登录密钥并绑定到当前账号，之后输入用户名即可密钥登录；服务端只保存公钥。</p>
          </div>
          <button class="icon-btn" title="关闭" :disabled="Boolean(deletingKeyId)" @click="closeKeyManage">
            <AppIcon name="close" :size="18" />
          </button>
        </div>
        <div class="modal-body">
          <div v-if="keyManageError" class="key-manage-error">
            <span>{{ keyManageError }}</span>
            <button class="btn ghost tiny" @click="loadLoginKeys">重试</button>
          </div>
          <div v-else-if="loadingKeys && !loginKeys.length" class="root-manage-loading">
            <span class="load-spinner"></span>
            <span>正在加载登录密钥…</span>
          </div>
          <div v-else-if="!loginKeys.length" class="key-empty">
            <div class="key-empty-icon"><AppIcon name="key" :size="24" /></div>
            <strong>尚未绑定登录密钥</strong>
            <p>在桌面客户端或安卓客户端的账号/登录页点击“生成并绑定本机密钥”，成功后会在列表中显示。</p>
          </div>
          <div v-else class="key-list">
            <div v-for="key in loginKeys" :key="key.id" class="key-item">
              <div class="key-item-icon"><AppIcon name="key" :size="18" /></div>
              <div class="key-item-main">
                <strong>{{ key.name }}</strong>
                <span class="key-algorithm">{{ key.algorithm || 'EC-P256-SHA256' }}</span>
                <div class="key-fingerprint" :title="key.fingerprint">{{ formatFingerprint(key.fingerprint) }}</div>
                <div class="key-meta">
                  添加于 {{ formatTime(key.createdAt) }}
                  <template v-if="key.lastUsedAt"> · 最近使用 {{ formatTime(key.lastUsedAt) }}</template>
                </div>
              </div>
              <button class="btn tiny danger" :disabled="deletingKeyId === key.id" @click="removeLoginKey(key)">
                {{ deletingKeyId === key.id ? '移除中…' : '移除' }}
              </button>
            </div>
          </div>
          <p class="form-hint key-manage-hint">Web 端登录仍使用用户名和密码；移除某台设备的密钥后，该设备通过此密钥登录的会话会立即失效。</p>
        </div>
      </div>
    </div>

    <div v-if="coverDialog.visible" class="modal-backdrop" @click.self="closeCoverDialog">
      <div class="modal-card cover-modal" role="dialog" aria-modal="true" aria-labelledby="cover-modal-title">
        <div class="modal-head">
          <h3 id="cover-modal-title">调整视频封面</h3>
          <button class="icon-btn" title="关闭" aria-label="关闭" :disabled="coverDialog.refreshing" @click="closeCoverDialog">
            <AppIcon name="close" :size="18" />
          </button>
        </div>
        <div class="modal-body cover-modal-body">
          <div class="cover-file-name" :title="coverDialog.path">{{ coverDialog.name }}</div>
          <div class="cover-preview">
            <img
              v-if="coverPreviewSrc && !coverDialog.previewFailed"
              :key="coverPreviewSrc"
              :src="coverPreviewSrc"
              alt="视频封面预览"
              @error="coverDialog.previewFailed = true"
            />
            <div v-else class="cover-preview-empty">
              <AppIcon name="video" :size="32" />
              <span>封面暂不可用</span>
            </div>
            <span v-if="coverDialog.refreshing" class="cover-preview-loading" aria-live="polite">
              <span class="load-spinner"></span>
              <span>抽帧中…</span>
            </span>
          </div>
          <p class="form-hint cover-status">{{ coverStatusText }}</p>
          <label for="cover-time-input">抽帧时间（秒）</label>
          <input
            id="cover-time-input"
            v-model="coverDialog.timeInput"
            class="text-input"
            type="number"
            min="0"
            step="0.1"
            inputmode="decimal"
            placeholder="留空 = 自动抽帧（约第 1 秒）"
            :disabled="coverDialog.refreshing"
            @keyup.enter="refreshCover(false)"
          />
          <p class="form-hint">
            填写 0 表示第一帧；留空由系统自动选帧（约 1 秒处，失败回退首帧）。指定时间抽帧失败时不会覆盖已有封面；时间超出视频时长时可能取到最后一帧。当前主要支持 H.264 编码的常见视频格式。
          </p>
          <p v-if="coverDialog.error" class="form-error">{{ coverDialog.error }}</p>
        </div>
        <div class="modal-actions cover-modal-actions">
          <button class="btn ghost" :disabled="coverDialog.refreshing" @click="closeCoverDialog">取消</button>
          <button class="btn ghost" :disabled="coverDialog.refreshing || coverDialog.loadingMeta" @click="refreshCover(true)">
            恢复自动
          </button>
          <button class="btn primary" :disabled="coverDialog.refreshing || coverDialog.loadingMeta" @click="refreshCover(false)">
            {{ coverDialog.refreshing ? '抽帧中…' : '重新抽帧' }}
          </button>
        </div>
      </div>
    </div>

    <div v-if="pendingDelete" class="modal-backdrop" @click.self="closeDelete">
      <div class="modal-card danger-modal" role="dialog" aria-modal="true" aria-label="确认删除">
        <div class="modal-head">
          <h3>确认删除</h3>
          <button class="icon-btn" title="关闭" @click="closeDelete"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body">
          <div class="danger-icon"><AppIcon name="trash" :size="22" /></div>
          <p>确定删除「<strong>{{ pendingDelete.name }}</strong>」吗？删除后可在顶部「回收站」还原。</p>
          <p class="form-hint">
            路径：{{ entryLocation(pendingDelete) }}
            <template v-if="pendingDelete.type !== 'directory'">（将移入回收站，可在回收站还原）</template>
          </p>
          <label v-if="pendingDelete.type === 'directory'" class="danger-check">
            <input v-model="deleteRecursive" type="checkbox" />
            <span>强制递归删除该文件夹及其中的全部内容（将整体移入回收站，可还原）</span>
          </label>
          <p v-if="pendingDelete.type === 'directory' && !deleteRecursive" class="form-hint">
            不勾选时只能删除空文件夹，非空文件夹会被保留并提示错误。
          </p>
          <p v-if="deleteError" class="form-error">{{ deleteError }}</p>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="deleting" @click="closeDelete">取消</button>
          <button class="btn danger" :disabled="deleting" @click="confirmDelete">
            {{ deleting ? '删除中…' : (pendingDelete.type === 'directory' && deleteRecursive ? '递归删除' : '删除') }}
          </button>
        </div>
      </div>
    </div>

    <div v-if="pendingBatchDelete" class="modal-backdrop" @click.self="closeBatchDelete">
      <div class="modal-card danger-modal" role="dialog" aria-modal="true" aria-label="确认批量删除">
        <div class="modal-head">
          <h3>确认批量删除</h3>
          <button class="icon-btn" title="关闭" @click="closeBatchDelete"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body">
          <div class="danger-icon"><AppIcon name="trash" :size="22" /></div>
          <p>确定删除所选的 <strong>{{ selectedEntries.length }}</strong> 项吗？删除后将移入回收站，可在顶部「回收站」还原。</p>
          <ul class="batch-delete-list">
            <li v-for="entry in selectedEntries.slice(0, 8)" :key="entryKey(entry)">
              <AppIcon :name="entry.type === 'directory' ? 'folder' : 'file'" :size="15" />
              <span class="batch-delete-name">{{ entry.name }}</span>
              <span class="batch-delete-location">{{ entryLocation(entry) }}</span>
            </li>
            <li v-if="selectedEntries.length > 8" class="batch-delete-more">
              … 以及另外 {{ selectedEntries.length - 8 }} 项
            </li>
          </ul>
          <label v-if="batchDeleteHasDirectory" class="danger-check">
            <input v-model="batchDeleteRecursive" type="checkbox" />
            <span>强制递归删除所选文件夹及其中的全部内容（将整体移入回收站，可还原）</span>
          </label>
          <p v-if="batchDeleteHasDirectory && !batchDeleteRecursive" class="form-hint">
            未勾选递归删除时，非空文件夹会保留并作为失败项返回。
          </p>
          <p v-else-if="!batchDeleteHasDirectory" class="form-hint">所选项目均为文件。</p>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="batchDeleting" @click="closeBatchDelete">取消</button>
          <button class="btn danger" :disabled="batchDeleting || !selectedEntries.length" @click="confirmBatchDelete">
            {{ batchDeleting ? '删除中…' : (batchDeleteHasDirectory && batchDeleteRecursive ? `递归删除 ${selectedEntries.length} 项` : `删除 ${selectedEntries.length} 项`) }}
          </button>
        </div>
      </div>
    </div>

    <!-- 重命名 -->
    <div v-if="renameDialog.visible" class="modal-backdrop" @click.self="closeRenameDialog">
      <div class="modal-card" role="dialog" aria-modal="true" aria-label="重命名">
        <div class="modal-head">
          <h3>重命名</h3>
          <button class="icon-btn" title="关闭" @click="closeRenameDialog"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body">
          <label for="rename-input">新名称</label>
          <input
            id="rename-input"
            v-model="renameDialog.name"
            class="text-input"
            type="text"
            maxlength="255"
            autocomplete="off"
            :disabled="renameDialog.saving"
            @keyup.enter="submitRename"
          />
          <p class="form-hint">当前位置：{{ renameDialog.root }}:/{{ renameDialog.path }}</p>
          <p v-if="renameDialog.error" class="form-error">{{ renameDialog.error }}</p>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="renameDialog.saving" @click="closeRenameDialog">取消</button>
          <button class="btn primary" :disabled="renameDialog.saving" @click="submitRename">
            {{ renameDialog.saving ? '保存中…' : '确定重命名' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 解压压缩包 -->
    <div v-if="extractDialog.visible" class="modal-backdrop" @click.self="closeExtractDialog">
      <div class="modal-card" role="dialog" aria-modal="true" aria-label="解压压缩包">
        <div class="modal-head">
          <h3>解压压缩包</h3>
          <button class="icon-btn" title="关闭" @click="closeExtractDialog"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body">
          <p class="form-hint">将解压到压缩包同目录下的同名文件夹（已存在时自动追加序号），原压缩包保留。</p>
          <p class="form-hint">压缩包：{{ extractDialog.name }}（{{ extractDialog.root }}:/{{ extractDialog.path }}）</p>
          <label for="extract-password-input">解压密码（无密码留空）</label>
          <input
            id="extract-password-input"
            v-model="extractDialog.password"
            class="text-input"
            type="password"
            autocomplete="off"
            :disabled="extractDialog.busy"
            @keyup.enter="submitExtract"
          />
          <p class="form-hint">rar/7z 与加密压缩包需要服务端安装 7-Zip；解压会校验子目录 WRITE 权限。</p>
          <div v-if="extractDialog.busy" class="extract-progress">
            <div class="progress-track">
              <div
                class="progress-bar"
                :class="{ indeterminate: extractDialog.totalBytes === 0 && extractDialog.processedEntries === 0 }"
                :style="extractDialog.totalBytes > 0 || extractDialog.processedEntries > 0 ? { width: extractDialog.percent + '%' } : null"
              ></div>
            </div>
            <p class="form-hint">
              <template v-if="extractDialog.totalBytes > 0">
                正在解压：{{ extractDialog.percent }}%（{{ formatBytes(extractDialog.processedBytes) }} / {{ formatBytes(extractDialog.totalBytes) }}<template v-if="extractDialog.totalEntries > 0">，{{ extractDialog.processedEntries }}/{{ extractDialog.totalEntries }} 项</template><template v-else-if="extractDialog.processedEntries > 0">，已处理 {{ extractDialog.processedEntries }} 项</template>）
              </template>
              <template v-else>正在分析压缩包…</template>
            </p>
          </div>
          <p v-if="extractDialog.error" class="form-error">{{ extractDialog.error }}</p>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="extractDialog.busy" @click="closeExtractDialog">取消</button>
          <button class="btn primary" :disabled="extractDialog.busy" @click="submitExtract">
            {{ extractDialog.busy ? '解压中…' : '开始解压' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 移动 / 复制 -->
    <div v-if="moveCopyDialog.visible" class="modal-backdrop" @click.self="closeMoveCopy">
      <div class="modal-card move-copy-modal" role="dialog" aria-modal="true" :aria-label="moveCopyDialog.mode === 'move' ? '移动到' : '复制到'">
        <div class="modal-head">
          <h3>{{ moveCopyDialog.mode === 'move' ? '移动到…' : '复制到…' }}</h3>
          <button class="icon-btn" title="关闭" @click="closeMoveCopy"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body move-copy-body">
          <p class="form-hint">已选择 {{ moveCopyDialog.items.length }} 项，选择目标文件夹后确认；可直接进入子文件夹，或在当前位置新建文件夹。</p>
          <div class="move-copy-toolbar">
            <select
              class="text-input move-copy-root"
              :value="moveCopyDialog.targetRoot"
              :disabled="moveCopyDialog.busy || roots.length <= 1"
              aria-label="目标共享目录"
              @change="moveCopySelectRoot($event.target.value)"
            >
              <option v-for="root in roots" :key="root.name" :value="root.name">{{ root.name }}</option>
            </select>
            <button
              class="btn ghost move-copy-new-btn"
              type="button"
              :disabled="moveCopyDialog.busy || moveCopyDialog.creatingFolder"
              @click="startMoveCopyNewFolder"
            >
              <AppIcon name="folderPlus" :size="16" /><span>新建文件夹</span>
            </button>
          </div>
          <div class="move-copy-path" aria-label="当前目标路径">
            <button
              class="move-copy-up"
              type="button"
              :disabled="!moveCopySegments.length || moveCopyDialog.busy || moveCopyDialog.loading"
              title="上一级"
              @click="moveCopyGoUp"
            >
              <AppIcon name="chevronLeft" :size="15" /><span>上一级</span>
            </button>
            <div class="move-copy-crumbs">
              <button
                class="move-copy-crumb"
                type="button"
                :disabled="moveCopyDialog.busy || moveCopyDialog.loading"
                @click="moveCopyEnterPath('')"
              >{{ moveCopyDialog.targetRoot }}</button>
              <template v-for="(segment, index) in moveCopySegments" :key="index">
                <span class="move-copy-crumb-sep">/</span>
                <button
                  class="move-copy-crumb"
                  type="button"
                  :disabled="moveCopyDialog.busy || moveCopyDialog.loading"
                  @click="moveCopyEnterPath(moveCopySegments.slice(0, index + 1).join('/'))"
                >{{ segment }}</button>
              </template>
            </div>
          </div>
          <div class="move-copy-list" aria-label="子文件夹">
            <div v-if="moveCopyDialog.newFolderVisible" class="move-copy-new-row">
              <input
                ref="moveCopyNewFolderInput"
                v-model="moveCopyDialog.newFolderName"
                class="text-input"
                type="text"
                placeholder="新文件夹名称"
                autocomplete="off"
                :disabled="moveCopyDialog.creatingFolder"
                @keyup.enter.stop="createMoveCopyFolder"
                @keydown.esc.stop="cancelMoveCopyNewFolder"
              />
              <button
                class="btn primary"
                type="button"
                :disabled="moveCopyDialog.creatingFolder || !moveCopyDialog.newFolderName.trim()"
                @click="createMoveCopyFolder"
              >{{ moveCopyDialog.creatingFolder ? '创建中…' : '创建' }}</button>
              <button class="btn ghost" type="button" :disabled="moveCopyDialog.creatingFolder" @click="cancelMoveCopyNewFolder">取消</button>
            </div>
            <p v-if="moveCopyDialog.newFolderError" class="form-error">{{ moveCopyDialog.newFolderError }}</p>
            <div v-if="moveCopyDialog.loading" class="move-copy-empty">加载中…</div>
            <div v-else-if="moveCopyDialog.loadError" class="move-copy-empty move-copy-empty-error">
              <span>{{ moveCopyDialog.loadError }}</span>
              <button class="btn ghost" type="button" @click="loadMoveCopyDirectories">重试</button>
            </div>
            <div v-else-if="!moveCopyDialog.directories.length" class="move-copy-empty">当前文件夹没有子文件夹，可直接确认</div>
            <template v-else>
              <button
                v-for="entry in moveCopyDialog.directories"
                :key="entry.path"
                class="move-copy-item"
                type="button"
                :disabled="moveCopyDialog.busy || moveCopyIsSelected(entry)"
                :title="moveCopyIsSelected(entry) ? '已选中的文件夹不能作为目标（不能移动到自身或其子文件夹）' : `进入 ${entry.name}`"
                @click="openMoveCopyDirectory(entry)"
              >
                <AppIcon name="folder" :size="17" />
                <span class="move-copy-item-name">{{ entry.name }}</span>
                <span v-if="moveCopyIsSelected(entry)" class="move-copy-item-tag">已选中</span>
                <AppIcon name="chevronRight" :size="15" />
              </button>
              <p v-if="moveCopyDialog.hasMoreDirectories" class="form-hint">文件夹较多，仅显示前 500 个，可进入子文件夹或新建文件夹。</p>
            </template>
          </div>
          <p class="form-hint">将{{ moveCopyDialog.mode === 'move' ? '移动' : '复制' }}到：<strong class="move-copy-target">{{ moveCopyTargetLabel }}</strong></p>
          <p v-if="moveCopyDialog.error" class="form-error">{{ moveCopyDialog.error }}</p>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="moveCopyDialog.busy" @click="closeMoveCopy">取消</button>
          <button class="btn primary" :disabled="moveCopyDialog.busy || moveCopyDialog.loading" @click="submitMoveCopy">
            {{ moveCopyDialog.busy ? '处理中…' : (moveCopyDialog.mode === 'move' ? `移动 ${moveCopyDialog.items.length} 项到这里` : `复制 ${moveCopyDialog.items.length} 项到这里`) }}
          </button>
        </div>
      </div>
    </div>

    <!-- 分享链接 -->
    <div v-if="shareDialog.visible" class="modal-backdrop" @click.self="closeShareDialog">
      <div class="modal-card share-modal" role="dialog" aria-modal="true" aria-label="分享链接">
        <div class="modal-head">
          <h3>分享链接</h3>
          <button class="icon-btn" title="关闭" @click="closeShareDialog"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body share-modal-body">
          <template v-if="shareDialog.target">
            <label for="share-ttl">有效期</label>
            <select id="share-ttl" v-model.number="shareDialog.ttlSeconds" class="text-input" :disabled="shareDialog.creating">
              <option :value="3600">1 小时</option>
              <option :value="86400">1 天</option>
              <option :value="604800">7 天（不超过服务端上限）</option>
            </select>
            <label for="share-password">提取密码（可选）</label>
            <input
              id="share-password"
              v-model="shareDialog.password"
              class="text-input"
              type="text"
              maxlength="64"
              autocomplete="off"
              spellcheck="false"
              placeholder="留空则无需密码；设置后为 4-64 位"
              :disabled="shareDialog.creating"
            />
            <div class="form-hint">设置后，打开链接需先输入提取密码；验证成功后在有效期内可直接下载。</div>
            <button class="btn primary share-create-btn" :disabled="shareDialog.creating" @click="submitShare">
              <AppIcon name="link" :size="16" />
              <span>{{ shareDialog.creating ? '创建中…' : `为「${shareDialog.target.name}」创建分享链接` }}</span>
            </button>
          </template>
          <p v-else class="form-hint">分享链接针对单个文件创建（目录请使用多选「打包下载」）。可在文件行右侧点击分享图标创建。</p>

          <div v-if="shareDialog.created" class="share-url-box">
            <div class="share-url-title">分享链接已创建（{{ shareDialog.created.fileName }}）</div>
            <div class="share-url-row">
              <input class="text-input" type="text" readonly :value="shareDialog.created.url" @focus="$event.target.select()" />
              <button class="btn ghost" @click="copyShareUrl(shareDialog.created.url)">复制</button>
            </div>
            <div v-if="shareDialog.created.passwordProtected" class="form-hint">
              提取密码：<strong>{{ shareDialog.createdPassword || '（创建时设置的密码）' }}</strong>
              · 打开链接后需先输入密码
            </div>
            <div class="form-hint">过期时间：{{ formatTime(shareDialog.created.expireAt) || '—' }}</div>
          </div>
          <p v-if="shareDialog.error" class="form-error">{{ shareDialog.error }}</p>

          <div class="share-list-head">
            <strong>已有分享</strong>
            <button class="btn tiny ghost" :disabled="shareDialog.loading" @click="loadShares">刷新</button>
          </div>
          <div v-if="shareDialog.loading" class="form-hint">正在加载分享链接…</div>
          <div v-else-if="!shareDialog.shares.length" class="form-hint">暂无分享链接</div>
          <div v-else class="share-list">
            <div v-for="share in shareDialog.shares" :key="share.code" class="share-item">
              <div class="share-item-main">
                <div class="share-item-name" :title="`${share.root}:/${share.path}`">
                  {{ share.fileName || share.path }}
                  <span v-if="share.passwordProtected" class="share-protected">密码保护</span>
                  <span v-if="share.expired" class="share-expired">已过期</span>
                </div>
                <div class="form-hint">
                  {{ share.root }}:/{{ share.path }} · 过期：{{ formatTime(share.expireAt) || '—' }}
                </div>
              </div>
              <div class="share-item-actions">
                <button class="btn tiny ghost" @click="copyShareUrl(share.url)">复制链接</button>
                <button class="btn tiny danger" :disabled="shareDialog.revokingCode === share.code" @click="revokeShare(share)">
                  {{ shareDialog.revokingCode === share.code ? '撤销中…' : '撤销' }}
                </button>
              </div>
            </div>
          </div>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="shareDialog.creating" @click="closeShareDialog">关闭</button>
        </div>
      </div>
    </div>

    <!-- 回收站 -->
    <div v-if="trashDialog.visible" class="modal-backdrop" @click.self="closeTrashDialog">
      <div class="modal-card trash-modal" role="dialog" aria-modal="true" aria-label="回收站">
        <div class="modal-head">
          <h3>回收站</h3>
          <button class="icon-btn" title="关闭" @click="closeTrashDialog"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body trash-modal-body">
          <div class="trash-toolbar">
            <span class="form-hint">删除的文件/目录会先移入回收站，可在保留期内还原；过期后自动清理。</span>
            <div class="trash-toolbar-actions">
              <button class="btn tiny ghost" :disabled="trashDialog.loading" @click="loadTrash">刷新</button>
              <button class="btn tiny danger" :disabled="!trashDialog.items.length || trashDialog.emptying" @click="emptyTrashAll">
                {{ trashDialog.emptying ? '清空中…' : '清空回收站' }}
              </button>
            </div>
          </div>
          <p v-if="trashDialog.error" class="form-error">{{ trashDialog.error }}</p>
          <div v-if="trashDialog.loading" class="form-hint">正在加载回收站…</div>
          <div v-else-if="!trashDialog.items.length" class="form-hint">回收站是空的</div>
          <div v-else class="trash-list">
            <div v-for="item in trashDialog.items" :key="item.id" class="trash-item">
              <div class="trash-item-icon">
                <AppIcon :name="item.directory ? 'folder' : 'file'" :size="18" />
              </div>
              <div class="trash-item-main">
                <div class="trash-item-name">{{ item.name }}</div>
                <div class="form-hint">
                  {{ item.root }}:/{{ item.originalPath }}
                </div>
                <div class="form-hint">
                  删除时间：{{ formatTime(item.deletedAt) }}
                  <template v-if="!item.directory"> · {{ formatBytes(item.size) }}</template>
                  · 清理时间：{{ item.expiresAt ? formatTime(item.expiresAt) : '永久保留' }}
                </div>
              </div>
              <div class="trash-item-actions">
                <button class="btn tiny primary" :disabled="trashDialog.busyId === item.id" @click="restoreTrashItem(item)">
                  {{ trashDialog.busyId === item.id ? '处理中…' : '还原' }}
                </button>
                <button class="btn tiny danger" :disabled="trashDialog.busyId === item.id" @click="purgeTrashItem(item)">永久删除</button>
              </div>
            </div>
          </div>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="Boolean(trashDialog.busyId) || trashDialog.emptying" @click="closeTrashDialog">关闭</button>
        </div>
      </div>
    </div>

    <!-- 客户端更新管理 -->
    <div v-if="updateDialog.visible" class="modal-backdrop" @click.self="closeUpdateDialog">
      <div class="modal-card update-modal" role="dialog" aria-modal="true" aria-label="客户端更新管理">
        <div class="modal-head">
          <h3>客户端更新管理</h3>
          <button class="icon-btn" title="关闭" @click="closeUpdateDialog"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body update-modal-body">
          <p class="form-hint">
            更新包与元数据保存在服务端 metadata/updates（可由 file-hub.updates.directory 配置）；安卓客户端按 versionCode 判断是否需要更新。
          </p>
          <div class="update-form">
            <div class="update-form-row">
              <div>
                <label for="update-platform">平台标识</label>
                <input id="update-platform" v-model="updateDialog.form.platform" class="text-input" type="text" placeholder="android" :disabled="updateDialog.uploading" />
              </div>
              <div>
                <label for="update-version">版本名</label>
                <input id="update-version" v-model="updateDialog.form.versionName" class="text-input" type="text" placeholder="例如 1.27.0" :disabled="updateDialog.uploading" />
              </div>
              <div>
                <label for="update-code">versionCode</label>
                <input id="update-code" v-model="updateDialog.form.versionCode" class="text-input" type="number" min="0" placeholder="例如 31" :disabled="updateDialog.uploading" />
              </div>
            </div>
            <label for="update-file">更新包文件（安卓为 APK，桌面端为安装包）</label>
            <div class="file-picker" :class="{ 'has-file': updateDialog.file, 'is-uploading': updateDialog.uploading }">
              <input
                id="update-file"
                ref="updateFileInput"
                type="file"
                class="file-picker-input"
                :disabled="updateDialog.uploading"
                @change="onUpdateFileChange"
              />
              <span class="file-picker-icon" aria-hidden="true">
                <AppIcon :name="updateDialog.file ? 'check' : 'upload'" :size="20" />
              </span>
              <span class="file-picker-copy">
                <strong class="file-picker-name" :title="updateDialog.file?.name || ''">
                  {{ updateDialog.file ? updateDialog.file.name : '点击选择更新包文件' }}
                </strong>
                <span class="file-picker-meta">
                  {{ updateDialog.file ? `${formatBytes(updateDialog.file.size)} · 点击可重新选择` : '支持 APK、安装包等文件，点击此区域浏览本地文件' }}
                </span>
              </span>
              <span class="file-picker-action" aria-hidden="true">{{ updateDialog.file ? '重新选择' : '浏览文件' }}</span>
            </div>
            <label for="update-notes">更新说明</label>
            <textarea id="update-notes" v-model="updateDialog.form.notes" class="text-input update-notes" rows="3" placeholder="本次更新内容（可选）" :disabled="updateDialog.uploading"></textarea>
            <div v-if="updateDialog.uploading" class="update-progress">
              <div class="update-progress-bar" :style="{ width: updateDialog.progress + '%' }"></div>
              <span>上传中 {{ updateDialog.progress }}%</span>
            </div>
            <p v-if="updateDialog.error" class="form-error">{{ updateDialog.error }}</p>
            <button class="btn primary" :disabled="updateDialog.uploading" @click="submitUpdate">
              {{ updateDialog.uploading ? '上传中…' : '上传并发布更新' }}
            </button>
          </div>

          <div class="share-list-head">
            <strong>已发布更新</strong>
            <button class="btn tiny ghost" :disabled="updateDialog.loading" @click="loadUpdates">刷新</button>
          </div>
          <div v-if="updateDialog.loading" class="form-hint">正在加载更新信息…</div>
          <div v-else-if="!updateDialog.items.length" class="form-hint">还没有发布过更新</div>
          <div v-else class="share-list">
            <div v-for="update in updateDialog.items" :key="update.platform" class="share-item">
              <div class="share-item-main">
                <div class="share-item-name">{{ update.platform }} · {{ update.versionName }} <span class="form-hint">({{ update.versionCode }})</span></div>
                <div class="form-hint">{{ update.fileName }} · {{ formatBytes(update.size) }} · 发布时间：{{ formatTime(update.publishedAt) }}</div>
                <div v-if="update.notes" class="form-hint">{{ update.notes }}</div>
              </div>
              <div class="share-item-actions">
                <button class="btn tiny danger" @click="deleteUpdateItem(update)">删除</button>
              </div>
            </div>
          </div>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="updateDialog.uploading" @click="closeUpdateDialog">关闭</button>
        </div>
      </div>
    </div>


    <!-- 数据备份 -->
    <div v-if="backupDialog.visible" class="modal-backdrop" @click.self="closeBackupDialog">
      <div class="modal-card share-modal" role="dialog" aria-modal="true" aria-label="数据备份">
        <div class="modal-head">
          <h3>数据备份</h3>
          <button class="icon-btn" title="关闭" @click="closeBackupDialog"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body share-modal-body">
          <p class="form-hint">
            备份内容为元数据库（用户/权限/下载链接/收藏/回收站/审计日志），SQLite 使用 VACUUM INTO 生成一致性快照并 gzip 压缩；开启 file-hub.backup.enabled 后按 cron 定时自动备份，默认每天 03:30，保留最近 7 份。
          </p>
          <div class="update-form-row">
            <button class="btn primary" :disabled="backupDialog.creating" @click="createBackupNow">
              <AppIcon name="backup" :size="16" />
              <span>{{ backupDialog.creating ? '备份中…' : '立即备份' }}</span>
            </button>
            <button class="btn ghost" :disabled="backupDialog.loading" @click="loadBackups">刷新</button>
          </div>
          <p v-if="backupDialog.error" class="form-error">{{ backupDialog.error }}</p>
          <div class="share-list-head">
            <strong>已有备份</strong>
            <span class="form-hint">{{ backupDialog.items.length }} 份</span>
          </div>
          <div v-if="backupDialog.loading" class="form-hint">正在加载备份列表…</div>
          <div v-else-if="!backupDialog.items.length" class="form-hint">暂无备份文件</div>
          <div v-else class="share-list">
            <div v-for="item in backupDialog.items" :key="item.name" class="share-item">
              <div class="share-item-main">
                <div class="share-item-name">{{ item.name }}</div>
                <div class="form-hint">{{ formatBytes(item.size) }} · 备份时间：{{ formatTime(item.createdAt) }}</div>
              </div>
              <div class="share-item-actions">
                <button class="btn tiny danger" :disabled="backupDialog.deleting === item.name" @click="deleteBackupItem(item)">
                  {{ backupDialog.deleting === item.name ? '删除中…' : '删除' }}
                </button>
              </div>
            </div>
          </div>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="backupDialog.creating" @click="closeBackupDialog">关闭</button>
        </div>
      </div>
    </div>

    <!-- 审计日志 -->
    <div v-if="auditDialog.visible" class="modal-backdrop" @click.self="closeAuditDialog">
      <div class="modal-card audit-modal" role="dialog" aria-modal="true" aria-label="审计日志">
        <div class="modal-head">
          <h3>审计日志</h3>
          <button class="icon-btn" title="关闭" @click="closeAuditDialog"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body audit-modal-body">
          <form class="audit-filters" @submit.prevent="searchAuditLogs">
            <select v-model="auditDialog.action" class="text-input" title="操作类型">
              <option value="">全部操作</option>
              <option v-for="(label, value) in AUDIT_ACTION_LABELS" :key="value" :value="value">{{ label }}</option>
            </select>
            <select v-model="auditDialog.outcome" class="text-input" title="操作结果">
              <option value="">全部结果</option>
              <option value="SUCCESS">成功</option>
              <option value="FAILURE">失败</option>
              <option value="DENIED">拒绝</option>
            </select>
            <input v-model="auditDialog.actor" class="text-input" type="text" placeholder="用户" />
            <input v-model="auditDialog.root" class="text-input" type="text" placeholder="共享目录" />
            <input v-model="auditDialog.keyword" class="text-input" type="text" placeholder="关键字（路径 / 目标 / 详情）" />
            <button class="btn primary" type="submit" :disabled="auditDialog.loading">查询</button>
            <button class="btn ghost" type="button" :disabled="auditDialog.loading" @click="resetAuditFilters">重置</button>
            <button class="btn tiny danger audit-clear-btn" type="button" :disabled="auditDialog.clearing || !auditDialog.total" @click="clearAuditLogs">
              {{ auditDialog.clearing ? '清空中…' : '清空日志' }}
            </button>
          </form>
          <p v-if="auditDialog.error" class="form-error">{{ auditDialog.error }}</p>
          <div class="audit-table-wrap">
            <table class="audit-table">
              <thead>
                <tr>
                  <th>时间</th>
                  <th>用户</th>
                  <th>操作</th>
                  <th>对象</th>
                  <th>结果</th>
                  <th>来源 IP</th>
                </tr>
              </thead>
              <tbody>
                <tr v-if="auditDialog.loading && !auditDialog.items.length">
                  <td colspan="6" class="form-hint">正在加载审计日志…</td>
                </tr>
                <tr v-else-if="!auditDialog.items.length">
                  <td colspan="6" class="form-hint">暂无审计日志</td>
                </tr>
                <tr v-for="item in auditDialog.items" :key="item.id">
                  <td class="audit-time">{{ formatTime(item.occurredAt) }}</td>
                  <td class="audit-actor">
                    {{ item.actor }}
                    <span v-if="item.actorRole" class="audit-role">{{ item.actorRole }}</span>
                  </td>
                  <td class="audit-action">{{ AUDIT_ACTION_LABELS[item.action] || item.action }}</td>
                  <td class="audit-object">
                    <div v-if="item.root || item.path || item.target" class="audit-primary">
                      {{ item.root ? item.root + ':' : '' }}{{ item.path || '' }}<span v-if="item.target"> → {{ item.target }}</span>
                    </div>
                    <div v-if="item.detail" class="audit-detail">{{ item.detail }}</div>
                  </td>
                  <td>
                    <span class="audit-outcome" :class="'outcome-' + String(item.outcome || '').toLowerCase()">
                      {{ AUDIT_OUTCOME_LABELS[item.outcome] || item.outcome }}
                    </span>
                  </td>
                  <td class="audit-ip">{{ item.clientIp || '—' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <div class="audit-pager">
            <span class="form-hint">共 {{ auditDialog.total }} 条 · 第 {{ auditDialog.page }} / {{ auditTotalPages }} 页</span>
            <div class="audit-pager-actions">
              <button class="btn tiny ghost" :disabled="auditDialog.loading || auditDialog.page <= 1" @click="loadAuditLogs(auditDialog.page - 1)">上一页</button>
              <button class="btn tiny ghost" :disabled="auditDialog.loading || auditDialog.page >= auditTotalPages" @click="loadAuditLogs(auditDialog.page + 1)">下一页</button>
            </div>
          </div>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="auditDialog.clearing" @click="closeAuditDialog">关闭</button>
        </div>
      </div>
    </div>

    <!-- 存储面板 -->
    <div v-if="storageDialog.visible" class="modal-backdrop" @click.self="closeStorageDialog">
      <div class="modal-card storage-modal" role="dialog" aria-modal="true" aria-label="存储面板">
        <div class="modal-head">
          <h3>存储面板</h3>
          <button class="icon-btn" title="关闭" @click="closeStorageDialog"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body storage-modal-body">
          <p v-if="storageDialog.error" class="form-error">{{ storageDialog.error }}</p>
          <div v-if="storageDialog.loading && !storageDialog.data" class="form-hint">正在统计存储占用…</div>
          <template v-if="storageDialog.data">
            <div class="storage-summary">
              <div class="storage-stat">
                <span class="storage-stat-label">总占用</span>
                <strong>{{ formatBytes(storageDialog.data.totals.size) }}</strong>
              </div>
              <div class="storage-stat">
                <span class="storage-stat-label">文件</span>
                <strong>{{ storageDialog.data.totals.files }}</strong>
              </div>
              <div class="storage-stat">
                <span class="storage-stat-label">目录</span>
                <strong>{{ storageDialog.data.totals.directories }}</strong>
              </div>
              <div class="storage-stat">
                <span class="storage-stat-label">回收站</span>
                <strong>{{ formatBytes(storageDialog.data.totals.trashSize) }}</strong>
                <em>{{ storageDialog.data.totals.trashFiles }} 个文件</em>
              </div>
            </div>
            <div class="storage-section-head">
              <strong>各共享目录</strong>
              <span class="form-hint">统计时间：{{ formatTime(storageDialog.data.generatedAt) }}</span>
              <button class="btn tiny ghost" :disabled="storageDialog.loading" @click="loadStorageOverview(true)">
                {{ storageDialog.loading ? '统计中…' : '重新统计' }}
              </button>
            </div>
            <div class="storage-roots">
              <div v-for="root in storageDialog.data.roots" :key="root.root" class="storage-root-card">
                <div class="storage-root-head">
                  <strong>{{ root.root }}</strong>
                  <span v-if="!root.available" class="storage-offline">目录不可用</span>
                  <span v-else class="storage-root-size">{{ formatBytes(root.size) }}</span>
                </div>
                <template v-if="root.available">
                  <div class="form-hint storage-root-meta">{{ root.files }} 个文件 · {{ root.directories }} 个目录 · 回收站 {{ formatBytes(root.trashSize) }}（{{ root.trashFiles }} 个文件）</div>
                  <div v-if="root.totalSpace" class="storage-disk">
                    <div class="storage-disk-bar"><span :style="{ width: diskUsagePercent(root) + '%' }"></span></div>
                    <div class="form-hint">磁盘已用 {{ formatBytes(root.totalSpace - root.freeSpace) }} / {{ formatBytes(root.totalSpace) }}（{{ diskUsagePercent(root) }}%）</div>
                  </div>
                  <div class="storage-types">
                    <div v-for="type in STORAGE_TYPES" :key="type.key" class="storage-type-row">
                      <span class="storage-type-name">{{ type.label }}</span>
                      <div class="storage-type-bar"><span :style="{ width: typePercent(root, type.key) + '%' }"></span></div>
                      <span class="storage-type-value">{{ formatBytes(root.types[type.key]?.size || 0) }} · {{ root.types[type.key]?.count || 0 }}</span>
                    </div>
                  </div>
                </template>
                <div v-else class="form-hint storage-root-meta">共享目录不存在或不可访问</div>
              </div>
            </div>
            <template v-if="storageDialog.data.largestFiles && storageDialog.data.largestFiles.length">
              <div class="storage-section-head"><strong>最大文件</strong></div>
              <div class="storage-largest">
                <div v-for="file in storageDialog.data.largestFiles" :key="file.root + ':' + file.path" class="storage-largest-row">
                  <span class="storage-largest-name" :title="file.root + ':' + file.path">{{ file.name }}</span>
                  <span class="form-hint storage-largest-path">{{ file.root }}/{{ file.path }}</span>
                  <span class="storage-largest-size">{{ formatBytes(file.size) }}</span>
                </div>
              </div>
            </template>
          </template>
        </div>
        <div class="modal-actions">
          <button class="btn ghost" :disabled="storageDialog.loading" @click="closeStorageDialog">关闭</button>
        </div>
      </div>
    </div>

    <transition name="toast">
      <div v-if="toast.visible" class="toast" :class="toast.type">
        <AppIcon :name="toast.type === 'error' ? 'alert' : 'check'" :size="17" />
        <span>{{ toast.message }}</span>
      </div>
    </transition>
  </div>
</template>