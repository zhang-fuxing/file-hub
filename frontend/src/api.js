const API_ROOT = new URL('../api/admin/', document.baseURI).toString().replace(/\/?$/, '/')
const AUTH_ROOT = new URL('../api/auth/', document.baseURI).toString().replace(/\/?$/, '/')
const SERVER_ROOT = new URL('../api/', document.baseURI).toString().replace(/\/?$/, '/')

let unauthorizedHandler = null

export function setUnauthorizedHandler(handler) {
  unauthorizedHandler = handler
}

async function requestUrl(url, options = {}, notifyUnauthorized = true) {
  const response = await fetch(url, { credentials: 'same-origin', ...options })
  if (response.status === 204) {
    return null
  }
  const text = await response.text()
  let body = null
  if (text) {
    try {
      body = JSON.parse(text)
    } catch {
      body = null
    }
  }
  if (!response.ok) {
    const message = body?.message || `请求失败 (${response.status})`
    const error = new Error(message)
    error.status = response.status
    if (response.status === 401 && notifyUnauthorized && unauthorizedHandler) {
      unauthorizedHandler()
    }
    throw error
  }
  return body
}

async function request(path, options = {}) {
  return requestUrl(API_ROOT + path, options)
}

async function authRequest(path, options = {}) {
  return requestUrl(AUTH_ROOT + path, { credentials: 'same-origin', ...options }, false)
}

async function authSessionRequest(path, options = {}) {
  return requestUrl(AUTH_ROOT + path, { credentials: 'same-origin', ...options })
}

function query(params) {
  const search = new URLSearchParams()
  Object.entries(params).forEach(([key, value]) => {
    search.set(key, value == null ? '' : String(value))
  })
  return search.toString()
}

export const serverApi = {
  info() {
    return requestUrl(`${SERVER_ROOT}server-info`, {}, false)
  }
}

export const authApi = {
  status() {
    return authRequest('status')
  },

  login(username, password) {
    return authRequest('login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password })
    })
  },

  logout() {
    return authRequest('logout', { method: 'POST' })
  },

  changePassword(currentPassword, newPassword) {
    return authRequest('change-password', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ currentPassword, newPassword })
    })
  },

  keys() {
    return authSessionRequest('keys')
  },

  deleteKey(id) {
    return authSessionRequest(`keys/${encodeURIComponent(id)}`, { method: 'DELETE' })
  }
}

export const adminApi = {
  apiRoot: API_ROOT,

  users() {
    return request('users')
  },

  createUser(payload) {
    return request('users', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },

  updateUser(id, payload) {
    return request(`users/${id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },

  deleteUser(id) {
    return request(`users/${id}`, { method: 'DELETE' })
  },

  resetUserPassword(id, password) {
    return request(`users/${id}/reset-password`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ password })
    })
  },

  clearUserKeys(id) {
    return request(`users/${id}/keys`, { method: 'DELETE' })
  },

  updateUserPermissions(id, permissions, pathPermissions) {
    const payload = { permissions }
    if (Array.isArray(pathPermissions)) payload.pathPermissions = pathPermissions
    return request(`users/${id}/permissions`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },

  roots() {
    return request('roots')
  },

  rootOptions() {
    return request('roots/options')
  },

  addRoot(payload) {
    return request('roots', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },

  updateRoot(name, payload) {
    return request(`roots/${encodeURIComponent(name)}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },

  deleteRoot(name) {
    return request(`roots/${encodeURIComponent(name)}`, { method: 'DELETE' })
  },

  browse(params, options = {}) {
    return request(`files?${query(params)}`, options)
  },

  createDirectory(root, path) {
    return request('directories', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ root, path })
    })
  },

  deleteEntry(root, path, recursive = false) {
    const params = { root, path }
    if (recursive) {
      params.recursive = true
    }
    return request(`files?${query(params)}`, { method: 'DELETE' })
  },

  deleteEntries(items, recursive = false) {
    return request('files/batch-delete', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ items, recursive: Boolean(recursive) })
    })
  },

  downloadUrl(root, path) {
    return `${API_ROOT}files/download?${query({ root, path })}`
  },

  thumbnailUrl(root, path, size = 160, version = '') {
    const params = { root, path, size }
    if (version) {
      params.v = version
    }
    return `${API_ROOT}files/thumbnail?${query(params)}`
  },

  thumbnailMeta(root, path) {
    return request(`files/thumbnail/meta?${query({ root, path })}`)
  },

  refreshThumbnail(payload) {
    return request('files/thumbnail/refresh', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },

  initUpload(payload) {
    return request('uploads', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },

  getUpload(uploadId) {
    return request(`uploads/${encodeURIComponent(uploadId)}`)
  },

  uploadPartUrl(uploadId, partNumber) {
    return `${API_ROOT}uploads/${encodeURIComponent(uploadId)}/parts/${partNumber}`
  },

  completeUpload(uploadId) {
    return request(`uploads/${encodeURIComponent(uploadId)}/complete`, { method: 'POST' })
  },

  cancelUpload(uploadId) {
    return request(`uploads/${encodeURIComponent(uploadId)}`, { method: 'DELETE' })
  },

  renameEntry(root, path, newName) {
    return request('files/rename', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ root, path, newName })
    })
  },

  moveEntries(items, targetRoot, targetPath) {
    return request('files/move', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ items, targetRoot, targetPath })
    })
  },

  copyEntries(items, targetRoot, targetPath) {
    return request('files/copy', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ items, targetRoot, targetPath })
    })
  },

  extractArchive(root, path, password = '') {
    const payload = password ? { root, path, password } : { root, path }
    return request('files/extract', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },
  startExtractTask(root, path, password = '') {
    const payload = password ? { root, path, password } : { root, path }
    return request('files/extract/tasks', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },
  getExtractTask(taskId) {
    return request(`files/extract/tasks/${encodeURIComponent(taskId)}`)
  },

  async archiveEntries(items) {
    const response = await fetch(`${API_ROOT}files/archive`, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ items })
    })
    if (!response.ok) {
      let message = `打包下载失败 (${response.status})`
      try {
        const body = await response.json()
        if (body?.message) message = body.message
      } catch {
        // 忽略非 JSON 错误体
      }
      if (response.status === 401 && unauthorizedHandler) unauthorizedHandler()
      throw new Error(message)
    }
    const disposition = response.headers.get('Content-Disposition') || ''
    let fileName = `filehub-${Date.now()}.zip`
    const match = /filename\*=UTF-8''([^;]+)/i.exec(disposition) || /filename="?([^";]+)"?/i.exec(disposition)
    if (match) {
      try {
        fileName = decodeURIComponent(match[1].trim())
      } catch {
        fileName = match[1].trim()
      }
    }
    return { blob: await response.blob(), fileName }
  },

  favorites() {
    return request('favorites')
  },

  addFavorite(root, path) {
    return request('favorites', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ root, path })
    })
  },

  removeFavorite(root, path) {
    return request(`favorites?${query({ root, path })}`, { method: 'DELETE' })
  },

  shares() {
    return request('shares')
  },

  createShare(root, path, ttlSeconds, password) {
    const payload = { root, path, ttlSeconds }
    if (password) payload.password = password
    return request('shares', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
  },

  revokeShare(code) {
    return request(`shares/${encodeURIComponent(code)}`, { method: 'DELETE' })
  },

  trash() {
    return request('trash')
  },

  restoreTrash(id) {
    return request(`trash/${encodeURIComponent(id)}/restore`, { method: 'POST' })
  },

  purgeTrash(id) {
    return request(`trash/${encodeURIComponent(id)}`, { method: 'DELETE' })
  },

  emptyTrash(root) {
    return request('trash/empty', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ root })
    })
  },

  updates() {
    return request('app-updates')
  },

  uploadUpdate(platform, file, meta = {}, onProgress) {
    return new Promise((resolve, reject) => {
      const params = new URLSearchParams()
      params.set('versionName', meta.versionName || '')
      params.set('versionCode', String(meta.versionCode ?? 0))
      params.set('notes', meta.notes || '')
      params.set('fileName', file.name)
      const xhr = new XMLHttpRequest()
      xhr.open('PUT', `${API_ROOT}app-updates/${encodeURIComponent(platform)}?${params.toString()}`)
      xhr.withCredentials = true
      xhr.setRequestHeader('Content-Type', 'application/octet-stream')
      xhr.upload.onprogress = (event) => {
        if (event.lengthComputable && onProgress) {
          onProgress(Math.round((event.loaded / event.total) * 100))
        }
      }
      xhr.onload = () => {
        let body = null
        try {
          body = xhr.responseText ? JSON.parse(xhr.responseText) : null
        } catch {
          body = null
        }
        if (xhr.status >= 200 && xhr.status < 300) {
          resolve(body)
          return
        }
        if (xhr.status === 401 && unauthorizedHandler) unauthorizedHandler()
        reject(new Error(body?.message || `上传失败 (${xhr.status})`))
      }
      xhr.onerror = () => reject(new Error('上传失败：网络错误'))
      xhr.send(file)
    })
  },

  deleteUpdate(platform) {
    return request(`app-updates/${encodeURIComponent(platform)}`, { method: 'DELETE' })
  },

  audit(params = {}) {
    return request(`audit?${query(params)}`)
  },

  clearAudit(before) {
    return request(before == null ? 'audit' : `audit?${query({ before })}`, { method: 'DELETE' })
  },

  storageOverview(refresh = false) {
    return request(`storage/overview${refresh ? '?refresh=true' : ''}`)
  },

  backups() {
    return request('backups')
  },

  createBackup() {
    return request('backups', { method: 'POST' })
  },

  deleteBackup(name) {
    return request(`backups/${encodeURIComponent(name)}`, { method: 'DELETE' })
  }
}