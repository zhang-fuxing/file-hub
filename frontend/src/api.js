const API_ROOT = new URL('../api/admin/', document.baseURI).toString().replace(/\/?$/, '/')

async function request(path, options = {}) {
  const response = await fetch(API_ROOT + path, options)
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
    throw error
  }
  return body
}

function query(params) {
  const search = new URLSearchParams()
  Object.entries(params).forEach(([key, value]) => {
    search.set(key, value == null ? '' : String(value))
  })
  return search.toString()
}

export const adminApi = {
  apiRoot: API_ROOT,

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

  deleteEntry(root, path) {
    return request(`files?${query({ root, path })}`, { method: 'DELETE' })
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