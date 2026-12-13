'use strict'

/** Error con estado HTTP y código estable que la API devuelve tal cual al backend. */
function httpError(status, code, message) {
  const error = new Error(message)
  error.status = status
  error.code = code
  return error
}

module.exports = { httpError }
