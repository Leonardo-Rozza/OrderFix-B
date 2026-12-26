#!/usr/bin/env python3
"""Fills the disposable copy: two invented workshops, each with an owner, an employee and data.

Every text of a workshop carries its marker (MARCA-NORTE or MARCA-SUR): a marker in the answer of the other
workshop, or of a visitor, is a leak. Writes accounts.json, openapi.json and brief.txt, all ignored by git.
"""
import json
import os
import secrets
import subprocess
import sys
import urllib.error
import urllib.request
import uuid

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = sys.argv[1].rstrip("/") if len(sys.argv) > 1 else "http://127.0.0.1:8080"


def call(method, path, body=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(BASE + path, data, headers, method=method)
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


def workshop(key, phone, pin):
    mark, password = f"MARCA-{key.upper()}", secrets.token_hex(12)
    owner, employee = f"titular@{key}.test", f"empleado@{key}.test"
    call("POST", "/api/auth/register", {"nombreTaller": f"Taller {key.title()}", "nombreAdmin": f"Titular {key}",
                                       "email": owner, "password": password, "documentosAceptados": []})
    # Invitations and verifications travel by email, which is off: the same result is written here.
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
    ids.update(presupuesto=quote["id"], articulo=article["id"], venta=sale["id"], salida=expense["id"])
    login(employee, password)
    return {"marca": mark, "titular": owner, "empleado": employee, "password": password, "ids": ids}, token


def main():
    if sql("select count(*) from users where email like 'titular@%.test'") != "0":
        sys.exit("This copy already has its workshops. To start again: docker compose down -v")
    norte, token = workshop("norte", "11 4000-000", "70")
    sur, _ = workshop("sur", "11 5000-000", "80")
    accounts = {"norte": norte, "sur": sur}
    private_file("accounts.json", json.dumps(accounts, indent=2, ensure_ascii=False))
    private_file("openapi.json", json.dumps(call("GET", "/v3/api-docs", token=token), ensure_ascii=False))
    with open(os.path.join(HERE, "brief.md"), encoding="utf-8") as template:
        private_file("brief.txt", template.read().replace("{{TARGET}}", BASE)
                     .replace("{{ACCOUNTS}}", json.dumps(accounts, indent=2, ensure_ascii=False)))
    print("Two workshops ready. Accounts in accounts.json, text for the task in brief.txt")


main()
