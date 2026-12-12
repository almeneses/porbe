# WhatsApp Web fijado

`2.3000.1055790926-alpha.html` es el último build anterior al cambio de WhatsApp Web
`2.3000.1055852612`, que redirige las sesiones deslogueadas a `/login/`. En esa página
`window.require('WAWebSocketModel')` es `null` y whatsapp-web.js 1.34.7 falla con
`Cannot read properties of null (reading 'Socket')`, sin emitir el QR.

El HTML se copia a `/app/.wwebjs_cache/` en la imagen y se usa con
`webVersion: 2.3000.1055790926-alpha` y `webVersionCache: { type: 'local' }`.

Retirar este pin cuando whatsapp-web.js publique una versión con el arreglo de
wwebjs/whatsapp-web.js#201990 o #202000.
