"""Authenticated HTTP client for live replay through api-gateway (Decision D19)."""

from __future__ import annotations

import logging
from typing import Any, Self

import httpx

logger = logging.getLogger(__name__)

TRANSACTION_ACCEPTED = (200, 201, 202)
FEEDBACK_ACCEPTED = (200, 202)


class GatewayClientError(RuntimeError):
    """Raised when the gateway refuses a request or cannot be reached."""


class GatewayClient:
    """Logs in as a SIMULATEUR account and posts transactions and chargebacks."""

    def __init__(
        self,
        base_url: str,
        username: str,
        password: str,
        timeout: float = 10.0,
        transport: httpx.BaseTransport | None = None,
    ) -> None:
        self._client = httpx.Client(base_url=base_url, timeout=timeout, transport=transport)
        self._username = username
        self._password = password
        self._access_token: str | None = None
        self._refresh_token: str | None = None

    def close(self) -> None:
        self._client.close()

    def __enter__(self) -> Self:
        return self

    def __exit__(self, *exc_info: object) -> None:
        self.close()

    def _set_tokens(self, payload: dict[str, Any]) -> None:
        access = payload.get("accessToken")
        if not isinstance(access, str) or not access:
            raise GatewayClientError("Token response has no accessToken")
        self._access_token = access
        refresh = payload.get("refreshToken")
        if isinstance(refresh, str) and refresh:
            self._refresh_token = refresh

    def login(self) -> None:
        try:
            response = self._client.post(
                "/api/v1/auth/login",
                json={"username": self._username, "password": self._password},
            )
        except httpx.HTTPError as exc:
            raise GatewayClientError(f"Login failed: {exc}") from exc
        if response.status_code != 200:
            raise GatewayClientError(
                f"Login failed for {self._username}: {response.status_code} {response.text[:200]}"
            )
        try:
            self._set_tokens(response.json())
        except ValueError as exc:
            raise GatewayClientError("Login response is not valid JSON") from exc
        logger.info("Authenticated as %s", self._username)

    def _refresh(self) -> bool:
        if not self._refresh_token:
            return False
        try:
            response = self._client.post(
                "/api/v1/auth/refresh",
                json={"refreshToken": self._refresh_token},
            )
        except httpx.HTTPError:
            return False
        if response.status_code != 200:
            return False
        try:
            self._set_tokens(response.json())
        except (ValueError, GatewayClientError):
            return False
        logger.info("Refreshed access token")
        return True

    def _request(self, method: str, path: str, payload: dict[str, Any]) -> httpx.Response:
        if self._access_token is None:
            self.login()
        headers = {"Authorization": f"Bearer {self._access_token}"}
        try:
            response = self._client.request(method, path, json=payload, headers=headers)
            if response.status_code == 401:
                # Token expired (15 min by default): refresh, or log in again,
                # then repeat the request once.
                if not self._refresh():
                    self.login()
                headers = {"Authorization": f"Bearer {self._access_token}"}
                response = self._client.request(method, path, json=payload, headers=headers)
        except httpx.HTTPError as exc:
            raise GatewayClientError(f"{method} {path} failed: {exc}") from exc
        return response

    def submit_transaction(self, payload: dict[str, Any]) -> int:
        response = self._request("POST", "/api/v1/transactions", payload)
        if response.status_code not in TRANSACTION_ACCEPTED:
            raise GatewayClientError(
                f"POST /api/v1/transactions refused for {payload.get('transNum')}: "
                f"{response.status_code} {response.text[:200]}"
            )
        return response.status_code

    def submit_feedback(self, feedback: dict[str, Any]) -> int:
        response = self._request("POST", "/api/v1/risk/feedback", feedback)
        if response.status_code not in FEEDBACK_ACCEPTED:
            raise GatewayClientError(
                f"POST /api/v1/risk/feedback refused for {feedback.get('transNum')}: "
                f"{response.status_code} {response.text[:200]}"
            )
        return response.status_code
