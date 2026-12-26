const API_ROOT = new URL('../api/admin/', document.baseURI).toString().replace(/\/?$/, '/')
const AUTH_ROOT = new URL('../api/auth/', document.baseURI).toString().replace(/\/?$/, '/')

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

  updateUserPermissions(id, permissions) {
    return request(`users/${id}/permissions`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ permissions })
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
  }
}