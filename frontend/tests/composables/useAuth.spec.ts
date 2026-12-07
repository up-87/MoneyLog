import { defineComponent } from 'vue'
import { mount } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import { EmailVerificationRequired, useAuth } from '@/composables/useAuth'

function jsonResponse(body: object, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

function mountAuth() {
  const Harness = defineComponent({ setup: () => useAuth(), template: '<div />' })
  const i18n = createI18n({
    legacy: false,
    locale: 'en',
    messages: { en: { requestFailed: 'Request failed', csrfFailed: 'CSRF failed', sessionExpired: 'Expired' } },
  })
  return mount(Harness, { global: { plugins: [i18n] } })
}

describe('useAuth', () => {
  afterEach(() => {
    localStorage.clear()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('restores a cookie-backed session with a CSRF-protected refresh request', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'access-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'uwe' }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()

    await wrapper.vm.initialize()

    expect(wrapper.vm.isAuthenticated).toBe(true)
    expect(wrapper.vm.currentUser).toBe('uwe')
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/auth/refresh', expect.objectContaining({
      headers: expect.objectContaining({ 'X-XSRF-TOKEN': 'csrf-token' }),
      credentials: 'same-origin',
    }))
    expect(fetchMock).toHaveBeenNthCalledWith(3, '/api/hello', {
      headers: { Authorization: 'Bearer access-token' },
    })
    wrapper.vm.dispose()
  })

  it('logs in and keeps the access token out of local storage', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'login-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()

    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    expect(wrapper.vm.isAuthenticated).toBe(true)
    expect(wrapper.vm.currentUser).toBe('alice')
    expect(localStorage.getItem('accessToken')).toBeNull()
    expect(fetchMock).toHaveBeenNthCalledWith(1, '/auth/login', expect.objectContaining({
      body: JSON.stringify({ username: 'alice', password: 'secret123' }),
    }))
    wrapper.vm.dispose()
  })

  it('registers without signing in until the email address is confirmed', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ username: 'new-user', email: 'new@example.com', verificationCode: 'ABCD-EFGH' }, 201))
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'confirmed-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'new-user' }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()

    const pending = await wrapper.vm.register({
      username: 'new-user', email: 'new@example.com', password: 'secret123', birthDate: '1980-05-03', acceptedTerms: true,
    })

    expect(fetchMock).toHaveBeenNthCalledWith(1, '/auth/register', expect.objectContaining({
      body: JSON.stringify({ username: 'new-user', email: 'new@example.com', password: 'secret123', birthDate: '1980-05-03', acceptedTerms: true }),
    }))
    expect(pending.verificationCode).toBe('ABCD-EFGH')
    expect(wrapper.vm.isAuthenticated).toBe(false)

    await wrapper.vm.verifyEmail('new-user', 'ABCD-EFGH')

    expect(fetchMock).toHaveBeenNthCalledWith(2, '/auth/verify-email', expect.objectContaining({
      body: JSON.stringify({ username: 'new-user', code: 'ABCD-EFGH' }),
    }))
    expect(wrapper.vm.currentUser).toBe('new-user')
    wrapper.vm.dispose()
  })

  it('tells an unconfirmed account apart from wrong credentials', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonResponse({
      username: 'alice', email: 'alice@example.com', error: 'Please confirm first.', emailVerificationRequired: true,
    }, 403)))
    const wrapper = mountAuth()

    const failure = await wrapper.vm.login({ username: 'alice', password: 'secret123' }).catch((error: unknown) => error)

    expect(failure).toBeInstanceOf(EmailVerificationRequired)
    expect((failure as InstanceType<typeof EmailVerificationRequired>).verification.email).toBe('alice@example.com')
    expect(wrapper.vm.isAuthenticated).toBe(false)
    wrapper.vm.dispose()
  })

  it('surfaces backend login errors without creating a session', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonResponse({ error: 'Invalid credentials' }, 401)))
    const wrapper = mountAuth()

    await expect(wrapper.vm.login({ username: 'alice', password: 'wrong-password' }))
      .rejects.toThrow('Invalid credentials')
    expect(wrapper.vm.isAuthenticated).toBe(false)
    expect(wrapper.vm.currentUser).toBe('')
    wrapper.vm.dispose()
  })

  it('does not retain an access token when loading the user fails', async () => {
    vi.stubGlobal('fetch', vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'unusable-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({}, 401)))
    const wrapper = mountAuth()

    await expect(wrapper.vm.login({ username: 'alice', password: 'secret123' })).rejects.toThrow('Expired')
    expect(wrapper.vm.isAuthenticated).toBe(false)
    wrapper.vm.dispose()
  })

  it('clears an existing session when refreshing fails', async () => {
    vi.stubGlobal('fetch', vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'login-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(jsonResponse({ error: 'Invalid refresh token' }, 401)))
    const wrapper = mountAuth()
    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    await wrapper.vm.refreshSession()

    expect(wrapper.vm.isAuthenticated).toBe(false)
    expect(wrapper.vm.currentUser).toBe('')
    wrapper.vm.dispose()
  })

  it('keeps the session when refreshing fails for a transient reason', async () => {
    vi.stubGlobal('fetch', vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'login-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValueOnce(jsonResponse({ error: 'Server error' }, 500)))
    const wrapper = mountAuth()
    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    await expect(wrapper.vm.refreshSession()).resolves.toBe(false)
    await expect(wrapper.vm.refreshSession()).resolves.toBe(false)

    expect(wrapper.vm.isAuthenticated).toBe(true)
    expect(wrapper.vm.currentUser).toBe('alice')
    wrapper.vm.dispose()
  })

  it('shares one refresh request between concurrent callers', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'login-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'refreshed-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()
    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    const results = await Promise.all([wrapper.vm.refreshSession(), wrapper.vm.refreshSession()])

    expect(results).toEqual([true, true])
    expect(fetchMock.mock.calls.filter(([url]) => url === '/auth/refresh')).toHaveLength(1)
    expect(wrapper.vm.accessToken).toBe('refreshed-token')
    wrapper.vm.dispose()
  })

  it('serializes refreshes across tabs with a Web Lock when available', async () => {
    const request = vi.fn((_name: string, task: () => Promise<unknown>) => task())
    vi.stubGlobal('navigator', { locks: { request } })
    vi.stubGlobal('fetch', vi.fn()
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'refreshed-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' })))
    const wrapper = mountAuth()

    await expect(wrapper.vm.refreshSession()).resolves.toBe(true)

    expect(request).toHaveBeenCalledWith('moneylog-auth-refresh', expect.any(Function))
    wrapper.vm.dispose()
  })

  it('refreshes an expired access token once and retries the API request', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'expired-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(jsonResponse({ error: 'Unauthorized' }, 401))
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'fresh-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(jsonResponse({ items: [] }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()
    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    await expect(wrapper.vm.apiFetch('/api/media')).resolves.toEqual({ items: [] })

    const retry = fetchMock.mock.calls[6]
    expect(retry[0]).toBe('/api/media')
    expect((retry[1].headers as Headers).get('Authorization')).toBe('Bearer fresh-token')
    expect(fetchMock).toHaveBeenCalledTimes(7)
    wrapper.vm.dispose()
  })

  it('shows the new username immediately after a rename', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'login-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alicia' }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()
    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    await wrapper.vm.changeUsername({ username: 'alicia', password: 'secret123' })

    expect(fetchMock.mock.calls[3][0]).toBe('/api/account/username')
    expect(fetchMock.mock.calls[3][1]).toEqual(expect.objectContaining({ method: 'PUT' }))
    expect(wrapper.vm.currentUser).toBe('alicia')
    expect(wrapper.vm.isAuthenticated).toBe(true)
    wrapper.vm.dispose()
  })

  it('clears local session state even when server-side logout fails', async () => {
    vi.stubGlobal('fetch', vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'login-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(jsonResponse({ error: 'Logout failed' }, 500)))
    const wrapper = mountAuth()
    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    await expect(wrapper.vm.logout()).rejects.toThrow('Logout failed')
    expect(wrapper.vm.isAuthenticated).toBe(false)
    expect(wrapper.vm.currentUser).toBe('')
    wrapper.vm.dispose()
  })

  it('changes the password with authentication and CSRF protection', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'login-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()
    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    await wrapper.vm.changePassword({ currentPassword: 'secret123', newPassword: 'changed123' })

    const [url, init] = fetchMock.mock.calls[3]!
    expect(url).toBe('/api/password')
    const headers = new Headers(init.headers)
    expect(headers.get('Authorization')).toBe('Bearer login-token')
    expect(headers.get('X-XSRF-TOKEN')).toBe('csrf-token')
    expect(init.body).toBe(JSON.stringify({ currentPassword: 'secret123', newPassword: 'changed123' }))
    wrapper.vm.dispose()
  })

  it('logs out without depending on a CSRF request', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'login-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()
    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    await wrapper.vm.logout()

    expect(fetchMock).toHaveBeenNthCalledWith(3, '/auth/logout', expect.objectContaining({
      method: 'POST',
      credentials: 'same-origin',
    }))
    expect(fetchMock).toHaveBeenCalledTimes(3)
    expect(wrapper.vm.isAuthenticated).toBe(false)
    wrapper.vm.dispose()
  })

  it('deletes the account with password, bearer authentication and CSRF then clears the session', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ accessToken: 'login-token', expiresIn: 900 }))
      .mockResolvedValueOnce(jsonResponse({ username: 'alice' }))
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()
    await wrapper.vm.login({ username: 'alice', password: 'secret123' })

    await wrapper.vm.deleteAccount('secret123')

    const request = fetchMock.mock.calls[3]
    expect(request[0]).toBe('/api/account')
    expect(request[1]).toEqual(expect.objectContaining({
      method: 'DELETE',
      body: JSON.stringify({ password: 'secret123' }),
    }))
    const headers = request[1].headers as Headers
    expect(headers.get('Authorization')).toBe('Bearer login-token')
    expect(headers.get('X-XSRF-TOKEN')).toBe('csrf-token')
    expect(wrapper.vm.isAuthenticated).toBe(false)
    wrapper.vm.dispose()
  })

  it('includes everywhere only when deleting the account in both apps', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mountAuth()

    await wrapper.vm.deleteAccount('secret123', true)

    expect(fetchMock.mock.calls[1][1].body).toBe(JSON.stringify({ password: 'secret123', everywhere: true }))
    wrapper.vm.dispose()
  })
})
