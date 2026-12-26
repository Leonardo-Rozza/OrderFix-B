# Prueba de seguridad con ARTEX

Cómo correr [ARTEX](https://github.com/BaaRai/ARTEX) contra una copia descartable de OrdenFix, en una máquina alquilada por
horas. Datos y precios leídos el 2026-12-25: conviene volver a mirarlos antes de contratar.

**Nunca en la Mac ni contra producción.** ARTEX maneja el Docker de la máquina donde corre, y es un proyecto joven que
corrigió fallas críticas en sus dos últimas versiones.

## Decisiones previas

### Dónde: Amazon EC2

| Proveedor | Qué dicen sus reglas | Costo de una máquina de 16 GB |
| --- | --- | --- |
| Amazon EC2 | [Permite probar máquinas propias](https://aws.amazon.com/security/penetration-testing/) sin pedir permiso. Prohíbe la denegación de servicio y las inundaciones de pedidos | [USD 0,167 por hora](https://aws.amazon.com/ec2/instance-types/t3/) (`t3.xlarge`, Virginia), más disco e IP |
| DigitalOcean | [Exige permiso escrito](https://www.digitalocean.com/legal/acceptable-use-policy) para cualquier prueba de seguridad | No usar |
| Hetzner | [Prohíbe escanear redes ajenas](https://www.hetzner.com/legal/cloud-server/); no dice nada de las propias | Más barato, pero habría que preguntar antes |

### Con qué modelo

ARTEX necesita una clave de API paga, y los proveedores limitan el uso ofensivo aunque la aplicación sea propia:

- **Claude:** los modelos generales pueden negarse a parte del trabajo. El
  [Cyber Verification Program](https://support.claude.com/en/articles/14604842-cyber-verification-program) reduce esos
  bloqueos. Una persona puede pedir el nivel *Defense Access*, que cubre encontrar y validar vulnerabilidades. El de
  pruebas de penetración es solo para organizaciones. *Defense Access* admite claves de API de hasta siete días, y
  solo hasta el 28 de febrero de 2027.
- **OpenAI:** la API necesita que aprueben a la [organización](https://developers.openai.com/api/docs/guides/daybreak); la
  aprobación individual no alcanza.

Se empieza por una prueba corta con un modelo general. Si se niega, se pide el acceso; no se disfraza el pedido.

### Cuánto

| Concepto | Estimación |
| --- | --- |
| Máquina, un día completo | USD 4 a 5 |
| Modelo, prueba corta (500.000 tokens) | USD 1 a 5 |
| Modelo, corrida completa (3.000.000 de tokens) | USD 8 a 30 |

Es un cálculo con Claude Sonnet 5.6 (USD 2 y USD 10 por millón de tokens de entrada y de salida), no una medición. El
máximo supone que todo es salida. El tope real se pone en el proveedor: comprar USD 20 de crédito y dejar **apagada** la
recarga automática.

## Qué prepara el laboratorio

Todo está en `ops/security-lab/`:

- `setup.sh`: crea claves nuevas, construye la aplicación, arma la red, carga los datos y comprueba el aislamiento.
- `seed.py`: dos talleres inventados, cada uno con titular, empleado, clientes, reparaciones, venta y salida. Cada texto
  lleva `MARCA-NORTE` o `MARCA-SUR`: ver una marca desde el otro taller es una fuga.
- `check.sh`: si algo dice `FAIL`, no se empieza.
- `brief.txt`: el pedido para ARTEX, con el alcance, las cuentas y las reglas. Se genera en la máquina.

Emails, Mercado Pago, Google, fotos y consultas al BCRA quedan apagados. La copia no puede abrir conexiones hacia afuera.

**No cubre:** las pantallas de la web, HTTPS, Cloudflare, Railway, las fotos en R2 ni Mercado Pago (eso va en la segunda
corrida).

## Pasos

### 1. Crear la máquina (titular de la cuenta)

1. En AWS, crear antes una alerta de gasto: Billing → Budgets → USD 30.
2. EC2 → Launch instance: Ubuntu Server 24.04, `t3.xlarge`, disco de 60 GB.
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

Tiene que terminar con `Isolation verified`.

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

1. System → LLM: cargar la clave de API. La carga su titular y no se comparte por chat.
2. System → Settings: 2 trabajadores, *traffic capture* y *agent traffic binding* encendidos. Sin eso no hay evidencia.
3. Crear la tarea con el texto de `brief.txt`, **Target gate encendido** y **Turbo apagado**.
4. En el alcance de la tarea, agregar una sola entrada: `10.77.0.1/32`.
5. En *Task egress*, confirmar que esa es la única dirección permitida.

### 5. Prueba corta y corrida completa

Mirar la primera tarea mientras trabaja. Sirve si inició sesión con las cuatro cuentas, hizo pedidos a la copia y el
modelo no se negó. Recién entonces crear la segunda con `ARTEX_TASK_BUDGET_TOKENS=3000000`.

Los límites de pedidos de OrdenFix quedan encendidos, como en producción: ver respuestas 429 es esperable.

### 6. Cerrar

1. Exportar el informe y el tráfico de cada hallazgo. Bajar también los registros de la copia:
   `docker compose logs api > registros.jsonl`. Con el encabezado `X-Support-Code` de una respuesta se encuentra su causa.
2. En AWS, **Terminate instance** y revisar que no queden discos. Detenerla no alcanza: el disco se sigue cobrando.
3. Borrar la clave de API y la clave SSH.

## Después

Un hallazgo cuenta solo si se reproduce a mano. Cada uno confirmado lleva una prueba que primero falla y después el arreglo.
Un informe vacío no demuestra que la aplicación sea segura: solo que esta corrida, con este presupuesto, no encontró nada.
