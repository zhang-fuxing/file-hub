import { reactive } from 'vue'
import { adminApi } from './api.js'

const STORAGE_KEY = 'download-service-upload-tasks-v1'
const runtime = new Map()
const listeners = new Set()
let processing = false

export const uploadState = reactive({
  tasks: [],
  drawerOpen: false
})

function createRuntime(file = null) {
  return { file, xhr: null, paused: false, cancelRequested: false, running: false }
}

function newId() {
  if (globalThis.crypto?.randomUUID) {
    return globalThis.crypto.randomUUID()
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`
}

function getRuntime(taskId) {
  let state = runtime.get(taskId)
  if (!state) {
    state = createRuntime()
    runtime.set(taskId, state)
  }
  return state
}

function persist() {
  try {
    const data = uploadState.tasks
      .filter((task) => task.status !== 'done')
      .map((task) => ({
        id: task.id,
        uploadId: task.uploadId,
        root: task.root,
        targetPath: task.targetPath,
        fileName: task.fileName,
        size: task.size,
        lastModified: task.lastModified,
        chunkSize: task.chunkSize,
        totalParts: task.totalParts,
        overwrite: task.overwrite
      }))
    localStorage.setItem(STORAGE_KEY, JSON.stringify(data))
  } catch {
    // localStorage 不可用或已满时不影响当前页面上传
  }
}

export function onFilesChanged(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

function notifyFilesChanged(task, path) {
  listeners.forEach((listener) => {
    try {
      listener({ root: task.root, path: path || task.targetPath, fileName: task.fileName })
    } catch {
      // ignore listener error
    }
  })
}

export function sumPartBytes(task) {
  if (!task.chunkSize || !task.totalParts || !task.uploadedParts?.length) {
    return 0
  }
  let total = 0
  for (const part of task.uploadedParts) {
    const start = part * task.chunkSize
    total += Math.min(task.chunkSize, task.size - start)
  }
  return Math.max(0, total)
}

function buildTask(fields) {
  return {
    id: fields.id || newId(),
    uploadId: fields.uploadId || null,
    root: fields.root,
    targetPath: fields.targetPath || '',
    fileName: fields.fileName,
    size: fields.size,
    lastModified: fields.lastModified || 0,
    chunkSize: fields.chunkSize || null,
    totalParts: fields.totalParts || 0,
    uploadedParts: fields.uploadedParts || [],
    uploadedBytes: fields.uploadedBytes || 0,
    overwrite: Boolean(fields.overwrite),
    status: fields.status || 'waiting',
    speed: 0,
    error: fields.error || '',
    errorStatus: fields.errorStatus || 0
  }
}

export function initializeUploads() {
  let saved = []
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (raw) {
      saved = JSON.parse(raw)
      if (!Array.isArray(saved)) saved = []
    }
  } catch {
    saved = []
  }
  for (const item of saved) {
    if (!item || !item.fileName || !item.root) continue
    const task = buildTask({
      ...item,
      status: item.uploadId ? 'needs-file' : 'error',
      error: item.uploadId ? '' : '上传任务已中断，请重新添加文件'
    })
    uploadState.tasks.push(task)
    runtime.set(task.id, createRuntime())
    if (task.uploadId) {
      refreshSavedTask(task)
    }
  }
  persist()
}

async function refreshSavedTask(task) {
  try {
    const info = await adminApi.getUpload(task.uploadId)
    task.chunkSize = info.chunkSize
    task.totalParts = info.totalParts
    task.uploadedParts = info.uploadedParts || []
    task.uploadedBytes = sumPartBytes(task)
    if (task.uploadedParts.length === task.totalParts) {
      try {
        task.status = 'finalizing'
        const result = await adminApi.completeUpload(task.uploadId)
        finishDone(task, result)
      } catch (error) {
        task.status = 'error'
        task.error = error.message || '完成上传失败'
      }
    } else {
      task.status = 'needs-file'
    }
  } catch (error) {
    if (error.status === 404) {
      task.uploadId = null
      task.uploadedParts = []
      task.uploadedBytes = 0
      task.status = 'needs-file'
      task.error = '上传会话已过期，请重新选择文件'
    } else {
      task.status = 'needs-file'
      task.error = `无法恢复上传进度：${error.message}`
    }
  }
  persist()
}

export function addFiles(root, targetDir, files) {
  const list = Array.from(files || [])
  if (!list.length) return
  for (const file of list) {
    let taskTarget = targetDir || ''
    const relative = file.webkitRelativePath || ''
    if (relative) {
      const segments = relative.split('/')
      segments.pop()
      if (segments.length) {
        taskTarget = [targetDir, ...segments].filter(Boolean).join('/')
      }
    }
    const task = buildTask({
      root,
      targetPath: taskTarget,
      fileName: file.name,
      size: file.size,
      lastModified: file.lastModified,
      status: 'waiting'
    })
    uploadState.tasks.push(task)
    runtime.set(task.id, createRuntime(file))
  }
  uploadState.drawerOpen = true
  persist()
  processQueue()
}

export function pauseTask(task) {
  if (task.status !== 'uploading') return
  const rt = getRuntime(task.id)
  rt.paused = true
  task.status = 'paused'
  task.speed = 0
  task.uploadedBytes = sumPartBytes(task)
  if (rt.xhr) {
    try {
      rt.xhr.abort()
    } catch {
      // ignore
    }
  }
  persist()
}

export function resumeTask(task) {
  const rt = getRuntime(task.id)
  if (!rt.file) {
    task.status = 'needs-file'
    return
  }
  rt.paused = false
  rt.cancelRequested = false
  task.error = ''
  task.status = 'waiting'
  persist()
  processQueue()
}

export function retryTask(task) {
  const rt = getRuntime(task.id)
  if (!rt.file) {
    task.status = 'needs-file'
    task.error = '请先重新选择原文件'
    persist()
    return
  }
  rt.paused = false
  rt.cancelRequested = false
  task.error = ''
  task.errorStatus = 0
  task.status = 'waiting'
  persist()
  processQueue()
}

export async function overwriteTask(task) {
  const rt = getRuntime(task.id)
  if (!rt.file) {
    task.status = 'needs-file'
    task.error = '请先重新选择原文件，再勾选覆盖上传'
    persist()
    return
  }
  const oldUploadId = task.uploadId
  task.overwrite = true
  task.uploadId = null
  task.uploadedParts = []
  task.uploadedBytes = 0
  task.error = ''
  task.errorStatus = 0
  rt.paused = false
  rt.cancelRequested = false
  task.status = 'waiting'
  persist()
  if (oldUploadId) {
    try {
      await adminApi.cancelUpload(oldUploadId)
    } catch {
      // 旧会话可能已完成或已过期
    }
  }
  processQueue()
}

export function attachFileToTask(task, file) {
  if (!file) return false
  if (file.name !== task.fileName || file.size !== task.size) {
    task.error = `请选择与任务匹配的文件：${task.fileName}（${task.size} 字节）`
    task.status = 'needs-file'
    persist()
    return false
  }
  const rt = getRuntime(task.id)
  rt.file = file
  rt.paused = false
  rt.cancelRequested = false
  task.error = ''
  task.status = 'waiting'
  persist()
  processQueue()
  return true
}

export async function cancelTask(task) {
  const rt = getRuntime(task.id)
  rt.cancelRequested = true
  rt.paused = false
  if (rt.xhr) {
    try {
      rt.xhr.abort()
    } catch {
      // ignore
    }
  }
  const uploadId = task.uploadId
  removeTask(task)
  if (uploadId) {
    try {
      await adminApi.cancelUpload(uploadId)
    } catch {
      // 会话可能已过期或已完成
    }
  }
}

export function removeTask(task) {
  const index = uploadState.tasks.findIndex((item) => item.id === task.id)
  if (index >= 0) {
    uploadState.tasks.splice(index, 1)
  }
  runtime.delete(task.id)
  persist()
}

export function clearCompleted() {
  for (let i = uploadState.tasks.length - 1; i >= 0; i--) {
    if (uploadState.tasks[i].status === 'done') {
      uploadState.tasks.splice(i, 1)
    }
  }
  persist()
}

function processQueue() {
  if (processing) return
  processing = true
  ;(async () => {
    try {
      while (true) {
        const task = uploadState.tasks.find((item) => item.status === 'waiting')
        if (!task) break
        const rt = getRuntime(task.id)
        if (!rt.file) {
          task.status = task.uploadId ? 'needs-file' : 'error'
          if (!task.uploadId) {
            task.error = '请重新选择文件'
          }
          continue
        }
        await runTask(task)
      }
    } finally {
      processing = false
      if (uploadState.tasks.some((item) => item.status === 'waiting')) {
        processQueue()
      }
    }
  })()
}

async function runTask(task) {
  const rt = getRuntime(task.id)
  const file = rt.file
  if (!file) {
    task.status = 'needs-file'
    return
  }
  rt.running = true
  rt.paused = false
  task.error = ''
  task.errorStatus = 0
  task.status = 'uploading'
  persist()
  try {
    let info
    if (!task.uploadId) {
      info = await adminApi.initUpload({
        root: task.root,
        targetPath: task.targetPath,
        fileName: task.fileName,
        size: task.size,
        overwrite: task.overwrite
      })
      task.uploadId = info.uploadId
    } else {
      try {
        info = await adminApi.getUpload(task.uploadId)
      } catch (error) {
        if (error.status !== 404) throw error
        info = await adminApi.initUpload({
          root: task.root,
          targetPath: task.targetPath,
          fileName: task.fileName,
          size: task.size,
          overwrite: task.overwrite
        })
        task.uploadId = info.uploadId
      }
    }
    task.chunkSize = info.chunkSize
    task.totalParts = info.totalParts
    task.uploadedParts = info.uploadedParts || []
    task.uploadedBytes = sumPartBytes(task)
    persist()

    const uploaded = new Set(task.uploadedParts)
    for (let part = 0; part < task.totalParts; part++) {
      if (rt.cancelRequested || rt.paused) break
      if (uploaded.has(part)) continue
      const result = await uploadPart(task, part, file)
      if (rt.cancelRequested) return
      if (rt.paused || result?.aborted) {
        task.status = 'paused'
        task.speed = 0
        task.uploadedBytes = sumPartBytes(task)
        persist()
        return
      }
      uploaded.add(part)
      task.uploadedParts = Array.from(uploaded).sort((a, b) => a - b)
      task.uploadedBytes = sumPartBytes(task)
      task.speed = 0
    }
    if (rt.cancelRequested) return
    if (rt.paused) {
      task.status = 'paused'
      task.speed = 0
      task.uploadedBytes = sumPartBytes(task)
      persist()
      return
    }
    if (uploaded.size < task.totalParts) {
      throw new Error('仍有分片未上传')
    }
    task.status = 'finalizing'
    task.speed = 0
    persist()
    const result = await adminApi.completeUpload(task.uploadId)
    finishDone(task, result)
  } catch (error) {
    if (rt.cancelRequested) return
    if (rt.paused) {
      task.status = 'paused'
      task.speed = 0
      task.uploadedBytes = sumPartBytes(task)
      persist()
      return
    }
    task.status = 'error'
    task.speed = 0
    task.error = error.message || '上传失败'
    task.errorStatus = error.status || 0
    task.uploadedBytes = sumPartBytes(task)
    persist()
  } finally {
    rt.running = false
    rt.xhr = null
  }
}

function finishDone(task, result) {
  task.status = 'done'
  task.speed = 0
  task.error = ''
  task.uploadedBytes = task.size
  task.completedPath = result?.path || task.targetPath
  persist()
  notifyFilesChanged(task, result?.path)
}

function uploadPart(task, partNumber, file) {
  const start = partNumber * task.chunkSize
  const end = Math.min(task.size, start + task.chunkSize)
  const baseBytes = sumPartBytes({
    ...task,
    uploadedParts: (task.uploadedParts || []).filter((p) => p !== partNumber)
  })
  const blob = file.slice(start, end)
  return new Promise((resolve, reject) => {
    const rt = getRuntime(task.id)
    const xhr = new XMLHttpRequest()
    rt.xhr = xhr
    let lastTime = performance.now()
    let lastLoaded = 0
    xhr.open('PUT', adminApi.uploadPartUrl(task.uploadId, partNumber))
    xhr.setRequestHeader('Content-Type', 'application/octet-stream')
    xhr.upload.onprogress = (event) => {
      if (!event.lengthComputable) return
      task.uploadedBytes = baseBytes + event.loaded
      const now = performance.now()
      const elapsed = (now - lastTime) / 1000
      if (elapsed >= 0.5) {
        task.speed = Math.max(0, (event.loaded - lastLoaded) / elapsed)
        lastTime = now
        lastLoaded = event.loaded
      }
    }
    xhr.onload = () => {
      rt.xhr = null
      if (xhr.status >= 200 && xhr.status < 300) {
        task.uploadedBytes = baseBytes + (end - start)
        resolve()
        return
      }
      let message = `分片 ${partNumber + 1} 上传失败 (${xhr.status})`
      try {
        const body = JSON.parse(xhr.responseText)
        if (body?.message) message = body.message
      } catch {
        // ignore
      }
      const error = new Error(message)
      error.status = xhr.status
      reject(error)
    }
    xhr.onerror = () => {
      rt.xhr = null
      reject(new Error('网络错误，分片上传失败'))
    }
    xhr.ontimeout = () => {
      rt.xhr = null
      reject(new Error('分片上传超时'))
    }
    xhr.onabort = () => {
      rt.xhr = null
      if (rt.paused || rt.cancelRequested) {
        resolve({ aborted: true })
      } else {
        reject(new Error('上传已取消'))
      }
    }
    xhr.send(blob)
  })
}