'use strict'

const { httpError } = require('./errors')

const invalid = (message) => httpError(422, 'INVALID_RECIPIENT', message)

/** Normaliza un número internacional y rechaza texto o extensiones inesperadas. */
function normalizePhoneNumber(value) {
  if (typeof value !== 'string' || value.trim() === '') {
    throw invalid('Indica el número de WhatsApp con código de país.')
  }

  const trimmed = value.trim()
  if (!/^[+\d\s().-]+$/.test(trimmed)) {
    throw invalid('El número de WhatsApp contiene caracteres no permitidos.')
  }

  const digits = trimmed.replace(/\D/g, '')
  if (digits.length < 8 || digits.length > 15) {
    throw invalid('Usa un número internacional de 8 a 15 dígitos, incluido el código de país.')
  }
  return digits
}

module.exports = { normalizePhoneNumber }
