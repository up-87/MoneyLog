import { readReceipt, type ReceiptReading } from './receipt'

/**
 * Reads a photo of a receipt on this device: Tesseract, in German and English, its program and
 * language files served by MoneyLog itself under /ocr/ (vite.config.ts). The photo is never sent
 * anywhere. Loaded only when someone scans, as its files are large.
 */
export async function scanReceipt(photo: Blob, onProgress?: (share: number) => void): Promise<ReceiptReading> {
  const { createWorker, OEM } = await import('tesseract.js')
  const worker = await createWorker(['deu', 'eng'], OEM.LSTM_ONLY, {
    workerPath: '/ocr/worker.min.js',
    corePath: '/ocr/core',
    langPath: '/ocr/lang',
    gzip: true,
    // Loaded from MoneyLog's own address, not a blob, so the security headers can stay strict.
    workerBlobURL: false,
    logger: message => {
      if (message.status === 'recognizing text') onProgress?.(message.progress)
    },
  })
  try {
    const { data } = await worker.recognize(photo)
    return readReceipt(data.text)
  } finally {
    await worker.terminate()
  }
}
