import { chooseVisit, readReceipt, receiptNames } from '@/lib/receipt'

const today = new Date(2026, 11, 7)

const supermarket = `REWE
Markt GmbH
Kölner Str. 12
50321 Brühl
UID Nr. DE812706034
Milch 1,19 B
Brot 2,49 B
Bananen 1,99 B
Zwischensumme 5,67
SUMME EUR 5,67
Geg. BAR EUR 10,00
Rückgeld EUR 4,33
Steuer % Netto Steuer Brutto
B= 7,0% 5,30 0,37 5,67
05.12.2026 18:43 Bon-Nr.:4711`

const restaurant = `Pizzeria Roma
Via Kreuzberg 3
10965 Berlin
Tisch 4
2 Pizza Margherita 17.80
1 Cola 3.20
Total 21.00
Date: 2026-12-06`

describe('readReceipt', () => {
  it('reads a German supermarket receipt', () => {
    const reading = readReceipt(supermarket, today)
    expect(reading.total).toBe(5.67)
    expect(reading.day).toBe('2026-12-05')
    expect(reading.store).toBe('REWE')
    expect(reading.postalCode).toBe('50321')
    expect(reading.town).toBe('brühl')
    expect(reading.country).toBe('DE')
  })

  it('reads a receipt with decimal points and an ISO date', () => {
    const reading = readReceipt(restaurant, today)
    expect(reading.total).toBe(21)
    expect(reading.day).toBe('2026-12-06')
    expect(reading.store).toBe('Pizzeria Roma')
    expect(reading.postalCode).toBe('10965')
  })

  it('takes the largest amount when no word names the total, and leaves out what it cannot find', () => {
    const reading = readReceipt('KIOSK\nZeitung 2,50\nKaffee 3,80\nDanke!', today)
    expect(reading.total).toBe(3.8)
    expect(reading.day).toBeUndefined()
    expect(reading.country).toBeUndefined()
  })

  it('takes no day from the future or long ago, and reads thousands marks', () => {
    const reading = readReceipt('Möbelhaus\n01.01.2019\n24.12.2026\n07.12.2026\nGesamtbetrag 1.299,00', today)
    expect(reading.day).toBe('2026-12-07')
    expect(reading.total).toBe(1299)
  })

  it('finds names on the receipt, ignoring case and spacing', () => {
    const reading = readReceipt(restaurant, today)
    expect(receiptNames(reading, 'PIZZERIA ROMA')).toBe(true)
    expect(receiptNames(reading, 'Phantasialand')).toBe(false)
  })
})

describe('chooseVisit', () => {
  const park = { id: 'park', placeName: 'Phantasialand', city: 'Brühl, North Rhine-Westphalia', country: 'DE', status: 'ACTIVE' }
  const fair = { id: 'fair', placeName: 'Cranger Kirmes', city: 'Herne', country: 'DE', status: 'DONE' }

  it('takes the visit going on, without a receipt or with one that fits its place', () => {
    expect(chooseVisit([fair, park])?.id).toBe('park')
    expect(chooseVisit([park], readReceipt('Imbiss\n50321 Brühl\nSumme 8,50', today))?.id).toBe('park')
  })

  it('leaves the visit going on when the receipt speaks against its place', () => {
    expect(chooseVisit([park], readReceipt('Tankstelle\n44623 Herne\nSumme 60,00', today))).toBeUndefined()
    expect(chooseVisit([park], readReceipt('Boulangerie\nFrance\nTotal 4,20', today))).toBeUndefined()
  })

  it('takes the visit whose place the receipt names, or without one going on, whose town it names', () => {
    expect(chooseVisit([park, fair], readReceipt('CRANGER KIRMES\nAusschank\nSumme 5,00', today))?.id).toBe('fair')
    expect(chooseVisit([fair], readReceipt('Bude 7\n44623 Herne\nSumme 3,00', today))?.id).toBe('fair')
    expect(chooseVisit([fair], readReceipt('Bude 7\n50667 Köln\nSumme 3,00', today))).toBeUndefined()
    expect(chooseVisit([fair])).toBeUndefined()
  })
})
