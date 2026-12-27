#!/usr/bin/env python3
"""Fills the disposable copy: two invented workshops, each with an owner, an employee and data.

Norte has paid its subscription; Sur is in its trial. Each one has a photo.
Every text of a workshop carries its marker (MARCA-NORTE or MARCA-SUR): a marker in the answer of the other
workshop, or of a visitor, is a leak. Writes accounts.json, openapi.json and brief.txt, all ignored by git.
"""
import hashlib
import json
import os
import secrets
import struct
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
BASE, WEB, DESK = sys.argv[1:4] if len(sys.argv) > 3 else [f"http://127.0.0.1:{port}" for port in (8080, 8081, 8082)]


def call(method, path, body=None, token=None, base=BASE, content_type="application/json", extra=None):
    headers = {"Content-Type": content_type, **(extra or {})}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = body if isinstance(body, bytes) or body is None else json.dumps(body).encode()
    request = urllib.request.Request(base + path, data, headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            text = response.read()
    except urllib.error.HTTPError as error:
        sys.exit(f"{method} {path} answered {error.code}: {error.read().decode()[:300]}")
    return json.loads(text) if text else None


def sql(query):
    command = 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atq'
    done = subprocess.run(["docker", "compose", "exec", "-T", "db", "sh", "-c", command],
                          cwd=HERE, input=query, capture_output=True, text=True)
    if done.returncode:
        sys.exit("SQL failed: " + done.stderr[:300])
    return done.stdout.strip()


def private_file(name, text):
    path = os.path.join(HERE, name)
    with open(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as out:
        out.write(text)


def login(email, password):
    return call("POST", "/api/auth/login", {"email": email, "password": password})["token"]


def picture(color):
    """A plain 64 x 64 PNG: each workshop has its own color, so its photo is recognizable."""
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    rows = (b"\0" + bytes(color) * 64) * 64
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 64, 64, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


def photo(repair, color, token):
    image, path = picture(color), f"/api/reparaciones/{repair}"
    intention = call("POST", path + "/cargas-foto", {
        "nombre": "equipo.png", "mimeType": "image/png", "bytes": len(image), "sha256": hashlib.sha256(image).hexdigest(),
        "momento": "INGRESO", "atestacion": {"confirmada": True}}, token, extra={"Idempotency-Key": str(uuid.uuid4())})
    call("PUT", f"{path}/cargas-foto/{intention['id']}/contenido", image, token, content_type="image/png")
    return call("POST", f"{path}/cargas-foto/{intention['id']}/finalizaciones", token=token)["id"]


def pay(token):
    """The whole purchase: checkout here, the buyer's step in the simulated Mercado Pago, the plan by its notices."""
    subscription = call("POST", "/api/pagos/suscripcion", token=token)["preapprovalId"]
    call("POST", f"/mercado-pago/{subscription}/confirmar?tarjeta=APRO", base=DESK)
    for _ in range(30):
        plan = call("GET", "/api/suscripcion", token=token)
        if plan["estado"] == "ACTIVA" and plan["accesoProHasta"]:
            return subscription
        time.sleep(1)
    sys.exit(f"The payment did not activate PRO: {plan['plan']} {plan['estado']}")


def workshop(key, phone, pin, color):
    mark, password = f"MARCA-{key.upper()}", secrets.token_hex(12)
    owner, employee = f"titular@{key}.test", f"empleado@{key}.test"
    # Registering demands the documents in force, as in production.
    documents = [document["id"] for document in call("GET", "/api/legales/documentos")]
    call("POST", "/api/auth/register", {"nombreTaller": f"Taller {key.title()}", "nombreAdmin": f"Titular {key}",
                                       "email": owner, "password": password, "documentosAceptados": documents})
    # The result of the verification and invitation emails, written here to go faster.
    sql(f"""update users set email_verificado = true where email = '{owner}';
            insert into users (username, password, email, role, active, taller_id, email_verificado, token_version)
            select 'Empleado {key}', password, '{employee}', 'USER', true, taller_id, true, 0
            from users where email = '{owner}';""")
    token = login(owner, password)
    ids = {"clientes": [], "equipos": [], "reparaciones": [], "seguimiento": []}
    for n in range(1, 4):
        client = call("POST", "/api/clientes", {
            "nombre": f"Cliente{n}", "apellido": mark, "telefono": f"{phone}{n}",
            "email": f"cliente{n}@{key}.test", "direccion": f"Calle {mark} {n}"}, token)
        device = call("POST", "/api/equipos", {
            "marca": "Samsung", "modelo": f"A{n}4", "tipo": "CELULAR", "descripcion": mark,
            "clienteId": client["id"]}, token)
        repair = call("POST", "/api/reparaciones", {
            "equipoId": device["id"], "descripcionProblema": f"Pantalla rota {mark}", "precioEstimado": 50000 * n,
            "pinDesbloqueo": f"{pin}{n}", "tieneBloqueoPantalla": True, "observaciones": f"Nota interna {mark}"}, token)
        ids["clientes"].append(client["id"])
        ids["equipos"].append(device["id"])
        ids["reparaciones"].append(repair["id"])
        ids["seguimiento"].append(repair["codigoSeguimiento"])
    first, second = ids["reparaciones"][:2]
    call("POST", f"/api/reparaciones/{first}/cobros", {
        "operacionId": str(uuid.uuid4()), "monto": 10000, "metodo": "EFECTIVO", "referencia": mark}, token)
    quote = call("POST", f"/api/reparaciones/{second}/presupuestos", {
        "items": [{"descripcion": f"Cambio de pantalla {mark}", "cantidad": 1, "precioUnitario": 90000}],
        "observaciones": mark}, token)
    article = call("POST", "/api/inventario", {
        "nombre": f"Funda {mark}", "sku": f"{key}-1", "precio": 9000, "costo": 4000, "stock": 20,
        "categoria": "Fundas"}, token)
    sale = call("POST", "/api/ventas", {
        "operacionId": str(uuid.uuid4()), "metodo": "EFECTIVO", "referencia": mark,
        "items": [{"articuloId": article["id"], "cantidad": 2, "precio": 9000}]}, token)
    expense = call("POST", "/api/salidas", {
        "operacionId": str(uuid.uuid4()), "monto": 3000, "metodo": "EFECTIVO", "categoria": "ENVIOS",
        "detalle": mark}, token)
    ids.update(presupuesto=quote["id"], articulo=article["id"], venta=sale["id"], salida=expense["id"], foto=photo(first, color, token))
    login(employee, password)
    return {"marca": mark, "titular": owner, "empleado": employee, "password": password, "ids": ids}, token


def main():
    if sql("select count(*) from users where email like 'titular@%.test'") != "0":
        sys.exit("This copy already has its workshops. To start again: docker compose down -v")
    norte, token = workshop("norte", "11 4000-000", "70", (200, 40, 40))
    norte["ids"]["suscripcion"] = pay(token)
    sur, _ = workshop("sur", "11 5000-000", "80", (40, 40, 200))
    accounts = {"norte": norte, "sur": sur}
    private_file("accounts.json", json.dumps(accounts, indent=2, ensure_ascii=False))
    private_file("openapi.json", json.dumps(call("GET", "/v3/api-docs", token=token), ensure_ascii=False))
    with open(os.path.join(HERE, "brief.md"), encoding="utf-8") as template:
        private_file("brief.txt", template.read().replace("{{TARGET}}", BASE).replace("{{WEB}}", WEB).replace("{{DESK}}", DESK)
                     .replace("{{ACCOUNTS}}", json.dumps(accounts, indent=2, ensure_ascii=False)))
    print("Two workshops ready. Accounts in accounts.json, text for the task in brief.txt")


main()
