from datetime import datetime, timezone
import json
import os
import random
import sys
import time
import uuid

import httpx

SERVICES = ["BOOKING_SYNC", "PAYMENT_GW", "NOTIFY_EMAIL"]


def log_json(level: str, message: str, **fields) -> None:
    """Emite logs estructurados en una sola linea JSON."""
    entry = {
        "timestamp": datetime.now(timezone.utc).isoformat(),
        "level": level,
        "service": "opspulse-simulator",
        "message": message,
        **fields,
    }
    print(json.dumps(entry, ensure_ascii=False), flush=True)


def load_config() -> dict:
    username = os.getenv("SIM_USERNAME", "").strip()
    password = os.getenv("SIM_PASSWORD", "")
    if not username or not password:
        log_json("ERROR", "Faltan SIM_USERNAME o SIM_PASSWORD en las variables de entorno")
        sys.exit(1)

    interval = float(os.getenv("SIM_INTERVAL_SECONDS", "2"))
    if interval < 0.2:
        interval = 0.2

    mode = os.getenv("SIM_MODE", "mixed").strip().lower()
    if mode not in {"normal", "error_spike", "high_latency", "mixed"}:
        log_json("WARN", "SIM_MODE no reconocido, se usa 'mixed'", configured_mode=mode)
        mode = "mixed"

    return {
        "api_url": os.getenv("SIM_API_URL", "http://127.0.0.1:8080").rstrip("/"),
        "username": username,
        "password": password,
        "mode": mode,
        "target_service": os.getenv("SIM_TARGET_SERVICE", "BOOKING_SYNC").strip().upper(),
        "interval": interval,
    }


def login(client: httpx.Client, username: str, password: str) -> str:
    """Obtiene un token JWT Bearer contra la API de OpsPulse."""
    resp = client.post(
        "/api/v1/auth/login",
        json={"username": username, "password": password},
    )
    resp.raise_for_status()
    return resp.json()["accessToken"]


def build_event(mode: str, target_service: str) -> dict:
    """Genera un evento simulado segun el modo configurado."""
    service = target_service if mode == "error_spike" else random.choice(SERVICES)

    if mode == "normal":
        return _success_event(service)

    if mode == "high_latency":
        latency = random.randint(1500, 4500)
        return {
            "serviceCode": service,
            "eventType": "WARNING",
            "httpStatus": 200,
            "latencyMs": latency,
            "message": f"Respuesta lenta detectada en {service} ({latency} ms)",
            "payloadSnapshot": {"mode": mode, "thresholdMs": 1200},
        }

    if mode == "error_spike":
        return _failure_event(service, mode)

    # Modo mixed: ~70% exito, ~15% lentitud, ~15% fallo
    roll = random.random()
    if roll < 0.70:
        return _success_event(service)
    if roll < 0.85:
        latency = random.randint(1100, 2800)
        return {
            "serviceCode": service,
            "eventType": "WARNING",
            "httpStatus": 200,
            "latencyMs": latency,
            "message": f"Latencia elevada en {service} ({latency} ms)",
            "payloadSnapshot": {"mode": mode},
        }
    return _failure_event(service, mode)


def _success_event(service: str) -> dict:
    return {
        "serviceCode": service,
        "eventType": "SUCCESS",
        "httpStatus": 200,
        "latencyMs": random.randint(60, 320),
        "message": f"Sincronizacion completada correctamente en {service}",
        "payloadSnapshot": {"batchSize": random.randint(1, 25)},
    }


def _failure_event(service: str, mode: str) -> dict:
    scenarios = [
        ("ERROR", 500, random.randint(400, 1200), "Error interno en el proveedor externo"),
        ("TIMEOUT", 504, random.randint(3000, 6000), "Timeout esperando respuesta del canal"),
        ("INVALID_PAYLOAD", 422, random.randint(80, 250), "Payload JSON inesperado: falta campo rateId"),
    ]
    event_type, http_status, latency, base_msg = random.choice(scenarios)
    return {
        "serviceCode": service,
        "eventType": event_type,
        "httpStatus": http_status,
        "latencyMs": latency,
        "message": base_msg,
        "payloadSnapshot": {"mode": mode, "externalRef": f"ext-{uuid.uuid4().hex[:8]}"},
    }


def main() -> None:
    cfg = load_config()
    log_json(
        "INFO",
        "Iniciando simulador de integraciones",
        api_url=cfg["api_url"],
        mode=cfg["mode"],
        target_service=cfg["target_service"],
        interval_seconds=cfg["interval"],
    )

    with httpx.Client(base_url=cfg["api_url"], timeout=10.0) as client:
        token = login(client, cfg["username"], cfg["password"])
        log_json("INFO", "Autenticado correctamente como AGENT", username=cfg["username"])

        while True:
            payload = build_event(cfg["mode"], cfg["target_service"])
            trace_id = f"sim-{payload['serviceCode'].lower()}-{uuid.uuid4().hex[:12]}"
            headers = {
                "Authorization": f"Bearer {token}",
                "X-Trace-Id": trace_id,
            }

            try:
                resp = client.post("/api/v1/events", json=payload, headers=headers)

                # Si el JWT expira, renovamos una vez y reintentamos
                if resp.status_code == 401:
                    log_json("INFO", "Token expirado, renovando sesion")
                    token = login(client, cfg["username"], cfg["password"])
                    headers["Authorization"] = f"Bearer {token}"
                    resp = client.post("/api/v1/events", json=payload, headers=headers)

                if resp.status_code == 201:
                    data = resp.json()
                    log_json(
                        "INFO",
                        "Evento enviado",
                        traceId=data["traceId"],
                        serviceCode=payload["serviceCode"],
                        eventType=payload["eventType"],
                        httpStatus=payload["httpStatus"],
                        incidentAction=data["incidentAction"],
                        ticketCode=data["ticketCode"],
                    )
                else:
                    log_json(
                        "ERROR",
                        "Respuesta inesperada de la API",
                        traceId=trace_id,
                        status=resp.status_code,
                        body=resp.text[:300],
                    )
            except httpx.RequestError as exc:
                log_json("ERROR", "Fallo de red comunicando con la API", traceId=trace_id, error=str(exc))

            time.sleep(cfg["interval"])


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        log_json("INFO", "Simulador detenido manualmente")
    