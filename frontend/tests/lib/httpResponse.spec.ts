import { readResponse } from '@/lib/httpResponse'

describe('readResponse', () => {
  it('returns parsed JSON and preserves backend error messages', async () => {
    const data = await readResponse<{ value: number }>(
      new Response('{"value":42}', { headers: { 'Content-Type': 'application/json' } }),
      'Request failed',
    )
    expect(data).toEqual({ value: 42 })

    await expect(readResponse(
      new Response('{"error":"Invalid input"}', {
        status: 400,
        headers: { 'Content-Type': 'application/json' },
      }),
      'Request failed',
    )).rejects.toThrow('Invalid input')
  })

  it('accepts empty successful responses without trying to parse JSON', async () => {
    await expect(readResponse(new Response(null, { status: 204 }), 'Request failed'))
      .resolves.toBeUndefined()
    await expect(readResponse(new Response('', { status: 200 }), 'Request failed'))
      .resolves.toBeUndefined()
  })

  it('never exposes HTML or JSON parser implementation errors', async () => {
    await expect(readResponse(
      new Response('<!doctype html><html></html>', {
        status: 200,
        headers: { 'Content-Type': 'text/html' },
      }),
      'Request failed',
    )).rejects.toThrow('Request failed (HTTP 200)')

    await expect(readResponse(
      new Response('{"broken"', {
        status: 500,
        headers: { 'Content-Type': 'application/json' },
      }),
      'Request failed',
    )).rejects.toThrow('Request failed (HTTP 500)')
  })
})
