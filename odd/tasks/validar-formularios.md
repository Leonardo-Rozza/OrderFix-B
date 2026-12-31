# Validar todos los formularios

Pedido del dueño (2026-12-31): revisar cada formulario, uno por uno. Donde se cargan fotos, solo fotos y nunca videos;
los textos reciben solo texto, sin emojis ni tiras largas de espacios; los números reciben solo números.

Rama `feat/validar-formularios` en los dos repositorios, encima de `feat/nombre-taller`. TDD: sí
(`./mvnw verify`, `npx vitest run`). Entrega: servidor primero, después la web. Revisión de Gentle AI: apagada en este clon.

## Qué se encontró

Se mandaron valores malos a cada campo de una copia local:

- Todos los textos aceptaban emojis, caracteres invisibles, espacios sin límite y números sin comillas.
- Un carácter nulo pegado en un texto o en una búsqueda respondía 409 «ya existe un registro», que no era cierto.
- Los números aceptaban `"12"` como texto y `""` como vacío.
- El teléfono del registro aceptaba cualquier cosa.
- El stock no tenía tope: dos ajustes enormes podían dejarlo en negativo.
- Las fotos ya estaban bien: el servidor abre la imagen entera y la web avisa que los videos no se guardan.

## La regla

| Dato | Servidor | Web |
| --- | --- | --- |
| Texto de un renglón | `@Texto` | `texto(max)` |
| Texto de varios renglones | `@Texto(renglones = true)` | `textoLargo(max)` |
| PIN y patrón (se guardan tal cual) | `@SinEmojis` | `textoExacto(max)` |
| Teléfono | `@TelefonoValido` | `TelefonoInput` |
| Número entero | JSON estricto y tope | `EnteroInput` |
| Importe | JSON estricto y `@Digits` | `MoneyInput` |

- Los espacios de más y los caracteres invisibles se limpian sin molestar a la persona. Los emojis se rechazan con un
  aviso en el campo: sacarlos en silencio cambiaría lo que escribió.
- Quedan permitidos los acentos, la ñ y los signos de escritura, y también ° © ® ™ №.
- En la importación de Excel los emojis se sacan solos, y la revisión muestra el nombre como va a quedar.
- Un dato viejo con emojis se sigue viendo. Al editarlo, el formulario pide sacarlos.
- Contraseñas, códigos y tokens no se tocan.

## Tareas

- [x] T1 Inventario de los campos de los dos lados y prueba con valores malos.
- [x] T2 Servidor: regla compartida, JSON estricto, topes y búsquedas.
- [x] T3 Servidor: `CamposDeTextoTest` falla si un campo nuevo no tiene regla o largo máximo.
- [x] T4 Web: regla compartida en todos los formularios, números y teléfonos que solo toman lo suyo.
- [x] T5 Web: `formularios.test.ts` falla si vuelve un `type="number"` o un texto suelto en un esquema.
- [x] T6 Repetir la prueba con valores malos contra la versión nueva y mirar las pantallas. Apareció que la búsqueda de
  Repuestos seguía fallando con un carácter nulo, y que «1,5» en una cantidad de Ventas terminaba en 15. Corregidos.
- [ ] T7 Baterías completas de los dos lados.
- [x] T8 Opinión del dueño (2026-12-31): le parece bien, y pidió publicarlo cuando pasen las baterías.
- [ ] T9 Publicar: servidor primero, después la web.
