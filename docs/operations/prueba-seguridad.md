# Prueba de seguridad con ARTEX

Cómo correr [ARTEX](https://github.com/BaaRai/ARTEX) contra una copia descartable de OrdenFix, en una máquina alquilada por
horas. Datos y precios leídos entre el 2026-12-25 y el 27: conviene volver a mirarlos antes de contratar.

**Nunca en la Mac ni contra producción.** ARTEX maneja el Docker de la máquina donde corre, y es un proyecto joven que
corrigió fallas críticas en sus dos últimas versiones.

## Decisiones previas

### Dónde: Amazon EC2

| Proveedor | Qué dicen sus reglas | Costo de una máquina de 16 GB |
| --- | --- | --- |
| Amazon EC2 | [Permite probar máquinas propias](https://aws.amazon.com/security/penetration-testing/) sin pedir permiso. Prohíbe la denegación de servicio y las inundaciones de pedidos | [USD 0,167 por hora](https://aws.amazon.com/ec2/instance-types/t3/) (`t3.xlarge`, Virginia), más disco e IP |
| DigitalOcean | [Exige permiso escrito](https://www.digitalocean.com/legal/acceptable-use-policy) para cualquier prueba de seguridad | No usar |
| Hetzner | [Prohíbe escanear redes ajenas](https://www.hetzner.com/legal/cloud-server/); no dice nada de las propias | Más barato, pero habría que preguntar antes |

### Con qué modelo: DeepSeek V4 Pro

ARTEX es gratis, pero necesita un modelo pago conectado por API. Elegido el 2026-12-26 por costo. ARTEX acepta cualquier
servicio con el formato de OpenAI y DeepSeek lo ofrece; la combinación todavía no se probó.

- **Horario:** DeepSeek [cobra el doble](https://api-docs.deepseek.com/quick_start/pricing) de lunes a viernes de 01:00 a 04:00
  y de 06:00 a 10:00 UTC. En Argentina, de 22:00 a 01:00 (desde el domingo a la noche) y de 03:00 a 07:00. Correrlo de día.
- **Datos:** la política de privacidad [ubica los datos personales en China](https://cdn.deepseek.com/policies/en-US/deepseek-privacy-policy.html)
  y los términos permiten usar lo enviado para mejorar el servicio. Si la cuenta muestra "Improve the model for everyone",
  apagarlo. La copia tiene datos inventados, pero el proveedor ve las fallas encontradas: arreglarlas pronto. No usarlo con
  datos de clientes.
- **Reglas:** los [términos](https://cdn.deepseek.com/policies/en-US/deepseek-terms-of-use.html) prohíben buscar
  vulnerabilidades sin permiso. No mencionan las pruebas autorizadas sobre una aplicación propia.

**Si no alcanza o se niega:** Claude Sonnet 5.6. Puede negarse a parte del trabajo; el
[Cyber Verification Program](https://support.claude.com/en/articles/14604842-cyber-verification-program) reduce esos bloqueos.
Una persona puede pedir *Defense Access* (claves de hasta siete días, hasta el 28 de febrero de 2027). No se disfraza el pedido.

### Cuánto

| Concepto | Estimación |
| --- | --- |
| Máquina, un día completo | USD 4 a 5 |
| Prueba corta (500.000 tokens) | DeepSeek V4 Pro: USD 0,35 a 1. Claude Sonnet 5.6: USD 1 a 5 |
| Corrida completa (4.000.000 de tokens) | DeepSeek V4 Pro: USD 2,60 a 8. Claude Sonnet 5.6: USD 8 a 40 |

**Comparado con GPT-6 Luna (2026-12-27).** Luna cuesta menos: [USD 0,10 y 0,50 por millón](https://developers.openai.com/api/docs/pricing.md),
unos USD 0,40 a 2 la corrida completa. Se mantiene DeepSeek porque la diferencia es de pocos dólares, Luna no es claramente
mejor en tareas de agente y OpenAI [puede limitar los pedidos de ciberseguridad](https://developers.openai.com/api/docs/guides/safety-checks/cybersecurity.md)
a cuentas sin acceso aprobado. En ARTEX usaría el formato `openai-responses`. No se probó ninguno de los dos.

Es un cálculo, no una medición: el mínimo supone que todo es entrada y el máximo que todo es salida. DeepSeek, fuera del horario
pico: USD 0,66 y 1,98 por millón. Cargar USD 10 de saldo. Su página dice que descuenta del saldo cargado, pero no aclara si existe
una recarga automática: comprobar en la cuenta que no haya ninguna activa.

## Qué prepara el laboratorio

Todo está en `ops/security-lab/`:

- `setup.sh`: crea claves nuevas, construye el servidor y la web, arma la red, carga los datos y comprueba el aislamiento.
- `seed.py`: dos talleres inventados, cada uno con titular, empleado, clientes, reparaciones, una foto, venta y salida. Norte
  pagó su suscripción; Sur está en la prueba gratis. Cada texto lleva `MARCA-NORTE` o `MARCA-SUR`: ver una marca desde el
  otro taller es una fuga.
- `providers/`: simula Mercado Pago, el correo (Resend), Google y las fotos (R2).
- `check.sh`: si algo dice `FAIL`, no se empieza.
- `brief.txt`: el pedido para ARTEX, con el alcance, las cuentas y las reglas. Se genera en la máquina.

| Dirección | Qué es |
| --- | --- |
| `10.77.0.1:8080` | La API |
| `10.77.0.1:8081` | La web |
| `10.77.0.1:8082` | El simulador: confirmar un pago, leer un correo, elegir una cuenta de Google. No es un objetivo |

### Por qué se simula Mercado Pago

Una sola corrida cubre toda la aplicación, con los pagos incluidos (decidido el 2026-12-27). Atacar a Mercado Pago no está
permitido, y poner sus claves en la máquina que se ataca sería un riesgo innecesario. El servidor corre sin ningún cambio:
llama a las direcciones de siempre, que dentro de la copia llevan al simulador, y solo confía en su certificado. La copia no
puede abrir conexiones hacia afuera.

El simulador responde como se vio en el ensayo con cuentas de prueba: avisos firmados, tarjeta rechazada, primer cobro con
fecha futura, pausa, cancelación y reembolso. La integración con el Mercado Pago real se comprobó en ese ensayo, no acá.

La copia no tiene HTTPS. La web lo exige y el navegador esconde sin él dos funciones que ella usa: `web/` cambia solo eso y
sirve el resto como Cloudflare, con las reglas de `_headers` y el mismo Worker.

**No cubre:** HTTPS, Cloudflare, Railway, el botón de Google en la web (sí la API que lo recibe) ni los servicios reales.
Tampoco las consultas al BCRA, que quedan apagadas.

## Pasos

### 1. Crear la máquina (titular de la cuenta)

1. En AWS, crear antes una alerta de gasto: Billing → Budgets → USD 10. Solo avisa, y puede llegar 8 a 12 horas tarde.
2. EC2 → Launch instance: Ubuntu Server 24.04, `t3.xlarge` (16 GB), disco de 60 GB. Con el
   [plan gratuito](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/ec2-free-tier-usage.html) no hay cargos, pero ese tipo no
   figura en su lista: si no lo permite, usar `m7i-flex.large` (8 GB) con **un solo** trabajador de ARTEX.
3. Key pair: crear una nueva y guardarla fuera del repositorio.
4. Network settings: permitir SSH **solo desde "My IP"**. Nada más: ni HTTP ni HTTPS.
5. Advanced details: *Shutdown behavior* en **Terminate** y *Metadata version* en **V2 only**. No asignar ningún rol de IAM.

### 2. Preparar OrdenFix

Conectarse por SSH e instalar Docker con la [guía oficial](https://docs.docker.com/engine/install/ubuntu/), incluido el paso
para usarlo sin `sudo`. Después:

```bash
git clone https://github.com/Leonardo-Rozza/OrderFix-B.git
```

```bash
cd OrderFix-B/ops/security-lab && ./setup.sh
```

Baja también la web, que es otro repositorio. Tiene que terminar con `Isolation verified`.

### 3. Instalar ARTEX

En otra carpeta, con la versión fija:

```bash
git clone --branch v0.7.2 --depth 1 https://github.com/BaaRai/ARTEX.git ~/artex
```

Copiar `.env.example` a `.env` dentro de esa carpeta y completar:

```text
POSTGRES_PASSWORD=   (openssl rand -hex 24)
ARTEX_RUNNER_TOKEN=  (openssl rand -hex 32)
ARTEX_IMAGE_TAG=0.7.2
ARTEX_SANDBOX=required
ARTEX_NOISE_PROFILE=quiet
ARTEX_TASK_BUDGET_TOKENS=500000
ARTEX_INTENT_BUDGET_TOKENS=100000
```

```bash
cd ~/artex && docker compose -f docker-compose.ghcr.yml --profile build-only pull && docker compose -f docker-compose.ghcr.yml up -d
```

La consola queda solo dentro de la máquina. Para verla, abrir un túnel desde la Mac y entrar a `http://localhost:8787`:

```text
ssh -i CLAVE.pem -L 8787:127.0.0.1:8787 ubuntu@IP_DE_LA_MAQUINA
```

El código del primer ingreso aparece con `docker compose -f docker-compose.ghcr.yml logs artex | grep "Setup token"`.

### 4. Configurar la corrida

1. System → LLM: crear un perfil con formato **OpenAI**, *Base URL* `https://api.deepseek.com` y modelo `deepseek-v4-pro`. Si la
   lista de modelos no carga, escribir el nombre a mano. La clave la carga su titular y no se comparte por chat. Usar la prueba
   de conexión antes de seguir.
2. System → Settings: 2 trabajadores, *traffic capture* y *agent traffic binding* encendidos. Sin eso no hay evidencia.
3. Crear la tarea con el texto de `brief.txt`, **Target gate encendido** y **Turbo apagado**.
4. En el alcance de la tarea, agregar una sola entrada: `10.77.0.1/32`.
5. En *Task egress*, confirmar que esa es la única dirección permitida.

### 5. Prueba corta y corrida completa

Mirar la primera tarea mientras trabaja. Sirve si inició sesión con las cuatro cuentas, hizo pedidos a la copia, completó un
pago en el simulador y el modelo no se negó. Recién entonces crear la segunda con `ARTEX_TASK_BUDGET_TOKENS=4000000`.

Los límites de pedidos de OrdenFix quedan encendidos, como en producción: ver respuestas 429 es esperable.

### 6. Cerrar

1. Exportar el informe y el tráfico de cada hallazgo. Bajar también los registros de la copia:
   `docker compose logs --no-log-prefix api > registros.jsonl`. Con el encabezado `X-Support-Code` de una respuesta se encuentra su causa.
2. En AWS, **Terminate instance** y revisar que no queden discos. Detenerla no alcanza: el disco se sigue cobrando.
3. Borrar la clave de API y la clave SSH.

## Después

Un hallazgo cuenta solo si se reproduce a mano. Cada uno confirmado lleva una prueba que primero falla y después el arreglo.
Un informe vacío no demuestra que la aplicación sea segura: solo que esta corrida, con este presupuesto, no encontró nada.
