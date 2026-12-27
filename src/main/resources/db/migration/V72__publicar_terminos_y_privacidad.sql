-- First published version of the terms and the privacy policy. From here on signing up requires accepting them and
-- existing users accept them on their next sign-in. The owner published it before the professional review and without
-- the holder's identity data, which the text itself says. These rows are append-only: a correction is a new version in
-- a new migration, never an edit of this file.

INSERT INTO legal_document (tipo, version, titulo, contenido, sha256, publicado_en)
SELECT 'TERMINOS', '1.0', 'Términos y Condiciones', c, encode(sha256(convert_to(c, 'UTF8')), 'hex'), now()
FROM (SELECT $doc$# Términos y Condiciones de OrdenFix

Versión 1.0

Estos términos regulan el uso de OrdenFix, un sistema online para que talleres de reparación gestionen sus órdenes de trabajo. Al crear una cuenta o usar el servicio, los aceptás. Si no estás de acuerdo, no uses OrdenFix.

## 1. Quién presta el servicio

OrdenFix es un servicio argentino en etapa de lanzamiento. En esta etapa se puede usar, pero todavía no se puede contratar el plan PRO y no se cobra nada.

El nombre o razón social, el CUIT y el domicilio de quien presta el servicio se van a publicar en una versión nueva de estos términos, antes de habilitar la contratación. Si los necesitás ahora, pedilos a contacto@orden-fix.com.ar.

En adelante, "OrdenFix" o "nosotros".

## 2. Algunas definiciones

- **Taller:** la persona o empresa que crea la cuenta y usa OrdenFix para su actividad.
- **Titular de la cuenta:** quien registra el taller y lo administra.
- **Empleado:** persona a la que el titular le da acceso.
- **Cliente del taller:** quien le lleva un equipo al taller para reparar. No tiene cuenta en OrdenFix ni contrata con nosotros.

## 3. Qué ofrece OrdenFix

OrdenFix permite registrar clientes, equipos, reparaciones, presupuestos, cobros, ventas de mostrador, salidas de dinero, cierres de caja e inventario, y compartir con cada cliente un enlace para seguir el estado de su reparación.

OrdenFix es una herramienta de gestión. No repara equipos, no interviene en la relación entre el taller y sus clientes y no es parte de los trabajos, precios, garantías o plazos que el taller acuerde con ellos.

Los comprobantes, resúmenes y cierres de caja que genera OrdenFix son constancias internas. **No son facturas ni reemplazan los comprobantes fiscales** que el taller deba emitir. Los cobros que registrás son anotaciones tuyas: OrdenFix no recibe ni administra el dinero de tus clientes.

Los reportes, las comparaciones entre períodos y las recomendaciones de compra se calculan automáticamente con lo que cargaste en tu cuenta. **Son estimaciones para ayudarte a decidir, no una indicación de comprar** ni un asesoramiento comercial, contable o financiero. No garantizan ventas ni ganancias futuras, y no tienen en cuenta lo que no registraste, las temporadas ni los pedidos que ya hiciste. Qué comprar, cuánto y cuándo lo decidís vos.

## 4. Tu cuenta

- Tenés que ser mayor de 18 años y estar autorizado a actuar en nombre del taller.
- Los datos del registro tienen que ser verdaderos y estar actualizados.
- Podés ingresar con email y contraseña o con tu cuenta de Google.
- Sos responsable de cuidar tus accesos y de lo que se haga con tu cuenta y con las de tus empleados.
- Cada persona debe usar su propio acceso. Si un empleado deja el taller, tenés que desactivar su cuenta.
- Si sospechás que alguien accedió sin permiso, cambiá la contraseña y avisanos a contacto@orden-fix.com.ar.

## 5. Planes, prueba y pagos

OrdenFix tiene un plan gratis, con los límites que se informan en la aplicación, y un plan PRO pago. Las cuentas nuevas incluyen un período de prueba, cuya duración se informa al registrarte. No pedimos tarjeta para la prueba y, cuando termina, no se cobra nada automáticamente.

Cuando termina la prueba o PRO, el taller pasa al plan gratis. **No se borra nada de lo que cargaste:** las funciones de PRO quedan en modo consulta, rige el límite mensual de reparaciones y los empleados no pueden ingresar hasta que vuelvas a activar PRO.

La contratación de PRO todavía no está habilitada. Cuando lo esté, si contratás:

- el precio, la moneda y la periodicidad son los que se muestran antes de confirmar;
- el pago se procesa a través de Mercado Pago y se renueva automáticamente hasta que lo canceles;
- si un pago de renovación no se acredita, conservás PRO durante 3 días corridos más para que puedas resolverlo;
- podés cancelar la renovación cuando quieras desde la sección Plan, y conservás PRO hasta el final del período que ya pagaste. Cancelar no genera una devolución por los días que quedan;
- te devolvemos los cobros duplicados o hechos por error, y los que la ley indique;
- si contratás con un precio promocional, antes de confirmar ves cuántos meses dura y qué precio sigue después. Ese paso al precio habitual forma parte de lo que contratás, y te lo recordamos por email antes de que ocurra;
- si el precio habitual cambia, te avisamos por email con al menos 30 días de anticipación, y podés cancelar antes de que se aplique.

Si contratás como consumidor, podés arrepentirte dentro de los 10 días corridos desde la contratación, sin costo y sin dar motivos, escribiendo a contacto@orden-fix.com.ar.

## 6. Uso permitido

No podés usar OrdenFix para:

- actividades ilegales, incluida la gestión de equipos que sepas que son robados o la alteración de su identificación;
- cargar datos de personas sin tener derecho a hacerlo;
- intentar acceder a datos de otros talleres, vulnerar la seguridad o sobrecargar el servicio;
- copiar, revender o explotar el sistema sin autorización.

## 7. Los datos de tus clientes

**Los datos que cargás son tuyos.** Nosotros los guardamos y procesamos solo para prestarte el servicio, siguiendo lo que hacés en la aplicación.

Respecto de los datos de tus clientes, vos sos el responsable ante ellos y ante la ley, y OrdenFix actúa por cuenta tuya. Eso significa que:

- tenés que informarles a tus clientes que vas a registrar sus datos y para qué;
- tenés que pedirles autorización antes de cargar fotos, PIN o patrón de desbloqueo, y cargarlos solo si la reparación lo necesita;
- no tenés que cargar contraseñas de bancos, billeteras, email, Apple, Google ni redes sociales;
- tenés que responder los pedidos de tus clientes sobre sus datos. Si nos escriben a nosotros, te avisamos y te ayudamos a responder.

Por nuestra parte, nos comprometemos a:

- usar esos datos únicamente para prestarte el servicio, sin venderlos ni usarlos para publicidad;
- mantener separados los datos de cada taller;
- aplicar medidas de seguridad y exigir confidencialidad a quienes puedan acceder;
- avisarte sin demora si un incidente de seguridad afecta tus datos;
- devolverte o eliminar los datos cuando cierres la cuenta.

La [Política de Privacidad](/privacidad) explica qué datos tratamos, con qué proveedores y por cuánto tiempo.

## 8. Disponibilidad del servicio

Trabajamos para que OrdenFix esté siempre disponible, pero puede haber interrupciones por mantenimiento, fallas o problemas de terceros. Cuando podamos preverlas, las avisamos.

Podemos modificar funciones del servicio. Si quitamos una función importante de un plan pago, te avisamos con anticipación.

Te recomendamos exportar tu información periódicamente.

## 9. Responsabilidad

Respondemos por los daños que causemos por incumplir estos términos o la ley. No respondemos por:

- la relación entre el taller y sus clientes, ni por las reparaciones;
- datos incorrectos o cargados sin autorización por el taller;
- las decisiones de compra, de precios o comerciales que el taller tome a partir de los reportes y las recomendaciones;
- accesos indebidos causados por no cuidar las contraseñas;
- fallas de servicios ajenos a nuestro control, como internet, Google, WhatsApp o Mercado Pago.

Nada de estos términos limita los derechos que la ley te reconoce y que no se pueden renunciar, incluidos los de defensa del consumidor cuando correspondan.

## 10. Propiedad intelectual

El software, la marca y el diseño de OrdenFix son nuestros o tenemos derecho a usarlos. Te damos permiso para usar el servicio mientras tengas cuenta. Ese permiso no te transfiere la propiedad del sistema.

## 11. Suspensión y baja

Podés cerrar tu cuenta cuando quieras, desde la aplicación si la opción está disponible o escribiendo a contacto@orden-fix.com.ar. El cierre se puede deshacer durante 7 días corridos. Después, eliminamos o anonimizamos los datos dentro de los 30 días siguientes, salvo los que la ley nos obligue a conservar.

Podemos suspender una cuenta si incumple estos términos de forma grave, si hay un riesgo de seguridad o si lo ordena una autoridad. Salvo urgencia, te avisamos antes para que puedas responder o corregirlo. En todos los casos vas a poder pedir una copia de tus datos, excepto que la ley lo impida.

Si dejamos de prestar el servicio, te avisamos con al menos 60 días de anticipación para que puedas exportar tu información.

## 12. Cambios en estos términos

Si cambiamos estos términos de forma relevante, publicamos una versión nueva y te pedimos que la aceptes al ingresar. En tu cuenta podés ver qué versión aceptaste y cuándo.

## 13. Ley aplicable

Se aplican las leyes de la República Argentina. Ante un conflicto intervienen los tribunales ordinarios que correspondan según la ley. Si sos consumidor, son competentes los de tu domicilio.

Antes de iniciar un reclamo, escribinos a contacto@orden-fix.com.ar para intentar resolverlo.
$doc$ AS c) AS texto;

INSERT INTO legal_document (tipo, version, titulo, contenido, sha256, publicado_en)
SELECT 'PRIVACIDAD', '1.0', 'Política de Privacidad', c, encode(sha256(convert_to(c, 'UTF8')), 'hex'), now()
FROM (SELECT $doc$# Política de Privacidad de OrdenFix

Versión 1.0

Esta política explica qué datos personales trata OrdenFix, para qué, con quién los comparte y cómo podés ejercer tus derechos, según la Ley 25.326 de Protección de los Datos Personales.

## 1. Quién es responsable

OrdenFix es un servicio argentino en etapa de lanzamiento. El nombre o razón social, el CUIT y el domicilio de su responsable se van a publicar en una versión nueva de esta política, antes de habilitar la contratación del plan PRO.

Para cualquier consulta sobre tus datos, incluido quién es el responsable, escribí a contacto@orden-fix.com.ar.

Hay dos situaciones distintas:

- **Si tenés una cuenta en OrdenFix** (titular o empleado de un taller), nosotros somos responsables de los datos de tu cuenta.
- **Si llevaste un equipo a un taller que usa OrdenFix**, el responsable de tus datos es ese taller. Nosotros los guardamos por cuenta suya. Podés dirigirte primero al taller, y si nos escribís a nosotros te ayudamos igual.

## 2. Qué datos tratamos

**De quienes tienen cuenta:**

- nombre, email, contraseña (guardada de forma que no podemos leerla) y rol;
- si ingresás con Google: tu nombre, tu email y el número interno con el que Google identifica tu cuenta. No recibimos tu contraseña de Google ni accedemos a tu correo, contactos o archivos;
- lo que cada persona registra en el taller, como cobros, ventas, salidas y cierres de caja, con la fecha y quién lo hizo. El titular del taller puede verlo;
- nombre, teléfono y datos de cobro del taller;
- plan contratado y estado de los pagos de la suscripción. No guardamos datos de tarjetas: los maneja Mercado Pago;
- documentos legales aceptados, con la fecha, la dirección IP y el navegador usados;
- dirección IP y registros técnicos, para proteger las cuentas y resolver fallas.

**De los clientes de los talleres, cargados por cada taller:**

- nombre, apellido, teléfono, email y dirección;
- datos del equipo: marca, modelo, IMEI, color y estado;
- información de la reparación: problema, presupuesto, cobros, fechas y garantía;
- fotos del equipo, si el taller las carga con autorización del cliente;
- PIN o patrón de desbloqueo, si el taller lo necesita para la reparación.

Un taller también puede anotar pagos a sus empleados o proveedores entre sus salidas de dinero.

El PIN y el patrón se guardan cifrados y **se eliminan cuando la reparación termina**: al marcarla como entregada, cancelada o abandonada.

## 3. Para qué los usamos

- crear y administrar las cuentas;
- prestar las funciones del servicio;
- mostrar al cliente del taller el estado de su reparación;
- enviar emails necesarios, como la verificación de la cuenta o el cambio de contraseña;
- cobrar la suscripción PRO;
- prevenir abusos, proteger la seguridad y resolver errores;
- cumplir obligaciones legales y responder reclamos.

No vendemos datos personales, no los usamos para publicidad y no usamos los datos de los clientes de los talleres para fines propios.

## 4. Datos obligatorios y opcionales

Para crear una cuenta son obligatorios el nombre del taller, tu nombre, tu email y una contraseña. Sin ellos no podemos darte acceso. El teléfono es opcional.

Cada taller decide qué datos les pide a sus clientes. Las fotos, el PIN y el patrón son siempre opcionales.

## 5. El enlace de seguimiento

Cada reparación puede tener un enlace público para que el cliente vea su estado. Muestra el código de seguimiento, el nombre y el teléfono del taller, la marca y el modelo del equipo, el estado, las fechas y el presupuesto.

No muestra datos de contacto del cliente, IMEI, PIN, patrón ni fotos. Cualquiera que tenga el enlace puede verlo y responder el presupuesto, así que conviene no compartirlo.

## 6. Con quién compartimos datos

Trabajamos con proveedores que nos ayudan a prestar el servicio y solo reciben lo necesario:

- **Railway:** servidores y base de datos.
- **Resend:** envío de emails.
- **Cloudflare:** publicación del sitio web, protección de las conexiones y almacenamiento de fotos. Todo lo que viaja entre tu navegador y OrdenFix pasa por su red, incluida tu dirección IP.
- **Vercel:** copia de respaldo de la publicación del sitio web. Si se usa, recibe tu dirección IP.
- **Mercado Pago:** cobro de la suscripción PRO. Trata los datos del pago según su propia política.
- **Sentry:** informes de errores de la aplicación. Recibe datos técnicos del error y números internos del taller y del usuario, sin nombre, teléfono ni email. Los guarda en la Unión Europea, aunque algunos datos de administración pueden estar en los Estados Unidos.
- **Google:** ingreso con cuenta de Google, si lo elegís, y tipografías del sitio. Recibe la dirección IP al cargar la página.

Cuando un taller usa el botón de WhatsApp, el mensaje se abre en su propia aplicación y se aplica la política de WhatsApp.

También podemos entregar datos a una autoridad que los pida con fundamento legal.

## 7. Datos fuera de la Argentina

Algunos de estos proveedores guardan o procesan datos en otros países, incluidos los Estados Unidos, que pueden tener reglas de protección distintas a las argentinas. Elegimos proveedores que asumen compromisos contractuales de seguridad y confidencialidad. Al crear tu cuenta prestás conformidad con estas transferencias, necesarias para prestar el servicio.

## 8. Cuánto tiempo los conservamos

- **Datos de la cuenta y del taller:** mientras la cuenta esté activa.
- **PIN y patrón:** hasta que la reparación termina (entregada, cancelada o abandonada).
- **Fotos:** hasta que el taller las elimine y, como máximo, 5 años desde que se cargan.
- **Registros técnicos y de errores:** hasta 90 días.
- **Constancias de documentos aceptados:** mientras exista la cuenta y durante el plazo en que puedan necesitarse ante un reclamo.
- **Datos de facturación:** el plazo que exijan las normas fiscales.

Si se cierra la cuenta del taller, hay 7 días corridos para deshacerlo. Después eliminamos o anonimizamos los datos dentro de los 30 días siguientes, salvo los que debamos conservar por ley. Las copias de respaldo se eliminan a medida que se renuevan.

## 9. Qué guardamos en tu navegador

Usamos el almacenamiento del navegador para mantener tu sesión iniciada, recordar tus preferencias (como el tema claro u oscuro), conservar una venta que estás armando y evitar que un cobro se registre dos veces. No usamos cookies de publicidad ni herramientas de seguimiento comercial.

## 10. Cómo protegemos los datos

Usamos conexiones cifradas, contraseñas protegidas, cifrado de los PIN y patrones, separación entre talleres, permisos por rol y límites ante intentos de acceso repetidos. Ningún sistema es infalible: si ocurre un incidente que pueda afectarte, te lo vamos a informar sin demora.

## 11. Tus derechos

Podés pedir en cualquier momento, y sin costo, acceder a tus datos, corregirlos, actualizarlos o eliminarlos. Escribí a contacto@orden-fix.com.ar contando qué necesitás. Podemos pedirte que acredites tu identidad.

- Los pedidos de **acceso** los respondemos dentro de los 10 días corridos.
- Los pedidos de **corrección, actualización o eliminación** los resolvemos dentro de los 5 días hábiles.

El derecho de acceso es gratuito a intervalos no inferiores a seis meses, salvo que acredites un interés legítimo, según el artículo 14, inciso 3, de la Ley 25.326. A veces la ley nos obliga a conservar ciertos datos; en ese caso te explicamos cuáles y por qué.

LA AGENCIA DE ACCESO A LA INFORMACIÓN PÚBLICA, en su carácter de Órgano de Control de la Ley N° 25.326, tiene la atribución de atender las denuncias y reclamos que interpongan quienes resulten afectados en sus derechos por incumplimiento de las normas vigentes en materia de protección de datos personales.

## 12. Menores de edad

OrdenFix está dirigido a talleres y no a menores de 18 años. Si un taller atiende a un menor, debe registrar los datos de su madre, padre o responsable.

## 13. Cambios en esta política

Si hacemos un cambio relevante, publicamos una versión nueva y te pedimos que la aceptes al ingresar. En tu cuenta podés consultar las versiones que aceptaste.
$doc$ AS c) AS texto;
