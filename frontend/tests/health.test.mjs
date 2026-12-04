import assert from 'node:assert/strict'
import { test, afterEach } from 'node:test'
import { fetchHealth } from '../src/features/health/healthApi.ts'

// 실제 서버 없이 fetch를 바꿔 끼워 응답별 상태 판정을 확인합니다.
const originalFetch = globalThis.fetch
afterEach(() => {
  globalThis.fetch = originalFetch
})

test('health check calls /api/health once and reports UP', async () => {
  const calls = []
  globalThis.fetch = async url => {
    calls.push(url)
    return new Response(JSON.stringify({ status: 'UP' }), { status: 200 })
  }
  assert.equal(await fetchHealth('https://api.example'), 'UP')
  assert.deepEqual(calls, ['https://api.example/api/health'])
})

test('health check reports DOWN on error status, bad body, or network failure', async () => {
  globalThis.fetch = async () => new Response('', { status: 503 })
  assert.equal(await fetchHealth(''), 'DOWN')

  globalThis.fetch = async () => new Response('not json', { status: 200 })
  assert.equal(await fetchHealth(''), 'DOWN')

  globalThis.fetch = async () => {
    throw new TypeError('Failed to fetch')
  }
  assert.equal(await fetchHealth(''), 'DOWN')
})

test('health check rethrows when the caller cancels it', async () => {
  const controller = new AbortController()
  globalThis.fetch = async () => {
    controller.abort()
    throw new DOMException('aborted', 'AbortError')
  }
  await assert.rejects(fetchHealth('', controller.signal), { name: 'AbortError' })
})
