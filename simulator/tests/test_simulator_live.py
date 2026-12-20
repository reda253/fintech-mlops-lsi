"""Tests for live simulator submission and delayed feedback via api-gateway."""

from __future__ import annotations

import json
from pathlib import Path

import httpx
import pytest

from app.client import GatewayClient, GatewayClientError
from app.main import SimulationError, build_parser, run_simulation


def _write_csv(tmp_path: Path) -> Path:
    rows = [
        (
            "trans_num,cc_num,trans_date_trans_time,amt,category,merchant,"
            "merch_lat,merch_long,is_fraud"
        ),
        "t3,2222222222222222,2020-07-14 05:00:00,520.0,shopping_net,Shop,40.7,-74.0,1",
        "t1,1111111111111111,2020-07-14 01:00:00,45.0,grocery_pos,Grocery,34.0,-118.0,0",
        "t2,3333333333333333,2020-07-14 03:00:00,250.0,entertainment,Cinema,41.8,-87.6,0",
    ]
    path = tmp_path / "transactions.csv"
    path.write_text("\n".join(rows) + "\n", encoding="utf-8")
    return path


def _gateway(recorded: list[httpx.Request], *, fail_transnum: str | None = None):
    def handler(request: httpx.Request) -> httpx.Response:
        recorded.append(request)
        if request.url.path == "/api/v1/auth/login":
            return httpx.Response(
                200,
                json={
                    "accessToken": "access-1",
                    "refreshToken": "refresh-1",
                    "tokenType": "Bearer",
                    "expiresIn": 900,
                    "refreshExpiresIn": 86400,
                },
            )
        if request.url.path == "/api/v1/transactions":
            assert request.headers["authorization"] == "Bearer access-1"
            payload = json.loads(request.content)
            if payload["transNum"] == fail_transnum:
                return httpx.Response(422, json={"title": "Unknown card"})
            return httpx.Response(201, json={"transNum": payload["transNum"]})
        if request.url.path == "/api/v1/risk/feedback":
            assert request.headers["authorization"] == "Bearer access-1"
            return httpx.Response(202)
        raise AssertionError(f"unexpected request {request.method} {request.url}")

    return handler


def _client(handler) -> GatewayClient:
    return GatewayClient(
        base_url="http://gateway.test",
        username="simulator",
        password="secret",
        transport=httpx.MockTransport(handler),
    )


def test_parser_defaults_to_dry_run_and_accepts_no_dry_run():
    parser = build_parser()
    assert parser.parse_args([]).dry_run is True
    assert parser.parse_args(["--no-dry-run"]).dry_run is False


def test_live_simulation_posts_in_order_and_drains_feedback(tmp_path):
    recorded: list[httpx.Request] = []
    client = _client(_gateway(recorded))
    try:
        summary = run_simulation(
            data_path=_write_csv(tmp_path),
            tps=10_000,
            feedback_delay=0,
            dry_run=False,
            client=client,
            sleep=lambda _: None,
        )
    finally:
        client.close()

    assert summary == {"transactions": 3, "sent": 3, "feedback_sent": 3, "failures": 0}
    paths = [request.url.path for request in recorded]
    assert paths[0] == "/api/v1/auth/login"
    transaction_bodies = [
        json.loads(request.content)
        for request in recorded
        if request.url.path == "/api/v1/transactions"
    ]
    assert [body["transNum"] for body in transaction_bodies] == ["t1", "t2", "t3"]
    assert set(transaction_bodies[0]) == {
        "transNum",
        "cardNumber",
        "transDateTime",
        "amount",
        "category",
        "merchant",
        "merchLat",
        "merchLong",
    }
    feedback_bodies = [
        json.loads(request.content)
        for request in recorded
        if request.url.path == "/api/v1/risk/feedback"
    ]
    assert [body["transNum"] for body in feedback_bodies] == ["t1", "t2", "t3"]
    assert [body["isFraud"] for body in feedback_bodies] == [False, False, True]
    assert all(body["reportedAt"].endswith("Z") for body in feedback_bodies)
    assert paths.count("/api/v1/auth/login") == 1


def test_refreshes_token_once_after_401():
    recorded: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        recorded.append(request)
        if request.url.path == "/api/v1/auth/login":
            return httpx.Response(
                200,
                json={"accessToken": "expired", "refreshToken": "refresh-1"},
            )
        if request.url.path == "/api/v1/auth/refresh":
            assert json.loads(request.content) == {"refreshToken": "refresh-1"}
            return httpx.Response(200, json={"accessToken": "fresh", "refreshToken": "refresh-2"})
        if request.url.path == "/api/v1/transactions":
            if request.headers["authorization"] == "Bearer expired":
                return httpx.Response(401)
            assert request.headers["authorization"] == "Bearer fresh"
            return httpx.Response(201, json={})
        raise AssertionError(request.url.path)

    client = _client(handler)
    try:
        assert client.submit_transaction({"transNum": "t1"}) == 201
    finally:
        client.close()
    assert [request.url.path for request in recorded] == [
        "/api/v1/auth/login",
        "/api/v1/transactions",
        "/api/v1/auth/refresh",
        "/api/v1/transactions",
    ]


def test_http_refusal_is_counted_and_raises(tmp_path):
    recorded: list[httpx.Request] = []
    client = _client(_gateway(recorded, fail_transnum="t2"))
    try:
        with pytest.raises(SimulationError, match="1 live request"):
            run_simulation(
                data_path=_write_csv(tmp_path),
                tps=10_000,
                feedback_delay=0,
                dry_run=False,
                client=client,
                sleep=lambda _: None,
            )
    finally:
        client.close()

    transaction_bodies = [
        json.loads(request.content)
        for request in recorded
        if request.url.path == "/api/v1/transactions"
    ]
    # t1 and t3 still posted after t2 was refused; t2 receives no chargeback label.
    assert [body["transNum"] for body in transaction_bodies] == ["t1", "t2", "t3"]
    feedback_bodies = [
        json.loads(request.content)
        for request in recorded
        if request.url.path == "/api/v1/risk/feedback"
    ]
    assert [body["transNum"] for body in feedback_bodies] == ["t1", "t3"]


def test_dry_run_never_touches_the_gateway(tmp_path):
    def handler(request: httpx.Request) -> httpx.Response:
        raise AssertionError(f"dry-run made an HTTP call: {request.url}")

    client = _client(handler)
    try:
        summary = run_simulation(
            data_path=_write_csv(tmp_path),
            tps=10_000,
            feedback_delay=0,
            dry_run=True,
            client=client,
            sleep=lambda _: None,
        )
    finally:
        client.close()

    assert summary["failures"] == 0
    assert summary["transactions"] == 3


def test_login_failure_raises_client_error():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(401, json={"title": "Bad credentials"})

    client = _client(handler)
    try:
        with pytest.raises(GatewayClientError, match="Login failed"):
            client.login()
    finally:
        client.close()
