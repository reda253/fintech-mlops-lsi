"""Simulator CLI entry point for replaying Sparkov transactions and chargebacks."""

from __future__ import annotations

import argparse
import logging
import sys
import time
from collections.abc import Callable
from pathlib import Path
from typing import Any

from .client import GatewayClient, GatewayClientError
from .config import settings
from .feedback import FeedbackScheduler
from .replayer import load_and_sort_transactions

logging.basicConfig(level=logging.INFO, format="%(asctime)s [SIMULATOR] %(message)s")
logger = logging.getLogger("simulator")


class SimulationError(RuntimeError):
    """Raised when at least one live request was refused or failed."""


def run_simulation(
    data_path: Path,
    tps: float = 10.0,
    feedback_delay: float = 120.0,
    dry_run: bool = True,
    limit: int | None = None,
    *,
    client: GatewayClient | None = None,
    sleep: Callable[[float], None] = time.sleep,
) -> dict[str, Any]:
    """Run chronological transaction playback and schedule delayed chargebacks."""
    if not data_path.is_file():
        logger.error(
            "Data file not found at %s (the dataset is not committed; pass --data-path)",
            data_path,
        )
        sys.exit(1)

    transactions = load_and_sort_transactions(data_path, limit=limit)
    scheduler = FeedbackScheduler(default_delay_seconds=feedback_delay)

    interval = 1.0 / max(tps, 0.1)
    logger.info(
        "Starting simulation: %d transactions, %.1f TPS, dry_run=%s",
        len(transactions),
        tps,
        dry_run,
    )

    live_client = None
    owns_client = False
    if not dry_run:
        if client is None:
            live_client = GatewayClient(
                base_url=settings.gateway_url,
                username=settings.auth_username,
                password=settings.auth_password,
            )
            owns_client = True
        else:
            live_client = client

    sent = 0
    feedback_sent = 0
    failures = 0

    def dispatch_due() -> None:
        nonlocal feedback_sent, failures
        for feedback in scheduler.get_due_feedbacks():
            if dry_run:
                logger.info(
                    "[FEEDBACK] [DRY-RUN] transNum=%s isFraud=%s",
                    feedback["transNum"],
                    feedback["isFraud"],
                )
                continue
            try:
                assert live_client is not None
                live_client.submit_feedback(feedback)
                feedback_sent += 1
                logger.info(
                    "[FEEDBACK] Dispatched true label for transNum=%s (isFraud=%s)",
                    feedback["transNum"],
                    feedback["isFraud"],
                )
            except GatewayClientError as exc:
                failures += 1
                logger.error("[FEEDBACK] Failed for transNum=%s: %s", feedback["transNum"], exc)

    try:
        if live_client is not None:
            live_client.login()

        for i, item in enumerate(transactions, 1):
            payload = item["payload"]
            trans_num = item["trans_num"]
            is_fraud = item["is_fraud"]

            if dry_run:
                logger.info(
                    "[%d/%d] [DRY-RUN] Sent transNum=%s amount=%.2f is_fraud=%s",
                    i,
                    len(transactions),
                    trans_num,
                    payload["amount"],
                    is_fraud,
                )
                scheduler.schedule(trans_num, is_fraud, delay_seconds=feedback_delay)
            else:
                assert live_client is not None
                try:
                    status = live_client.submit_transaction(payload)
                    sent += 1
                    logger.info(
                        "[%d/%d] Submitted transNum=%s status=%d",
                        i,
                        len(transactions),
                        trans_num,
                        status,
                    )
                except GatewayClientError as exc:
                    failures += 1
                    logger.error("[%d/%d] Transaction refused: %s", i, len(transactions), exc)
                else:
                    scheduler.schedule(trans_num, is_fraud, delay_seconds=feedback_delay)

            dispatch_due()

            if i < len(transactions):
                sleep(interval)

        if not dry_run and scheduler.pending_count:
            logger.info(
                "Waiting for %d pending chargeback(s) before exiting",
                scheduler.pending_count,
            )
            while scheduler.pending_count:
                dispatch_due()
                if scheduler.pending_count:
                    remaining = scheduler.seconds_until_next_due()
                    sleep(min(max(remaining, 0.01), 1.0))
    finally:
        if owns_client and live_client is not None:
            live_client.close()

    if dry_run:
        logger.info(
            "Simulation completed (dry-run). Pending chargeback feedback queue size: %d",
            scheduler.pending_count,
        )
    else:
        logger.info(
            "Simulation completed: %d/%d transactions accepted, %d feedback(s) sent, "
            "%d failure(s)",
            sent,
            len(transactions),
            feedback_sent,
            failures,
        )

    if failures:
        raise SimulationError(f"{failures} live request(s) failed")

    return {
        "transactions": len(transactions),
        "sent": sent,
        "feedback_sent": feedback_sent,
        "failures": failures,
    }


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Sparkov Transaction and Chargeback Simulator")
    parser.add_argument("--data-path", type=Path, default=Path(settings.data_path))
    parser.add_argument("--tps", type=float, default=settings.tps)
    parser.add_argument("--feedback-delay", type=float, default=settings.feedback_delay_seconds)
    parser.add_argument(
        "--dry-run",
        action=argparse.BooleanOptionalAction,
        default=settings.dry_run,
        help="Log payloads without calling the gateway (default); use --no-dry-run to go live",
    )
    parser.add_argument("--limit", type=int, default=settings.limit)
    return parser


def main() -> None:
    args = build_parser().parse_args()
    try:
        run_simulation(
            data_path=args.data_path,
            tps=args.tps,
            feedback_delay=args.feedback_delay,
            dry_run=args.dry_run,
            limit=args.limit,
        )
    except (SimulationError, GatewayClientError) as exc:
        logger.error("%s", exc)
        sys.exit(1)


if __name__ == "__main__":
    main()
