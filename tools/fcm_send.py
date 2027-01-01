#!/usr/bin/env python3
"""FCM HTTP v1 sender for «إشعارات عبد» — data-only by design.

WHY DATA-ONLY (2026-12-31): notification-payload messages received
while the app is in background are shown by the Android system tray
WITHOUT calling AbdFcmService.onMessageReceived, so they never reach
the in-app history (Abd confirmed tray arrival, empty history).
Data-only high-priority messages always run onMessageReceived,
which stores to history and shows the tray notification itself.

Runs inside GitHub Actions only, after these repo secrets exist:
  FCM_SERVICE_ACCOUNT_JSON  service-account key JSON (secret, never in code)
  FCM_DEVICE_TOKEN          Abd's device token from the app wizard (secret)

Payload carries only repo / status / workflow / run number.
Usage: fcm_send.py "<title>" "<body>" "<source>"
Requires: pip install google-auth requests (done in the workflow).
"""
import json
import os
import sys
import uuid

import requests
from google.auth.transport.requests import Request
from google.oauth2 import service_account


def main() -> int:
    mode = os.environ.get("FCM_MODE", "topic").strip().lower()
    sa_raw = os.environ.get("FCM_SERVICE_ACCOUNT_JSON", "")
    token = os.environ.get("FCM_DEVICE_TOKEN", "")
    topic = os.environ.get("FCM_TOPIC", "")
    if mode == "fingerprint":
        # First 6 + last 4 only: lets نهى compare secret vs phone.
        print("token_fingerprint:" + (token[:6] + "..." + token[-4:] if len(token) >= 12 else "missing"))
        return 0
    target = {"topic": topic} if mode == "topic" else {"token": token}
    if not sa_raw or not list(target.values())[0]:
        print("FCM sender inactive: secrets not set yet — skipping (honest no-op).")
        return 0
    title, body, source = (sys.argv[1:4] + ["إشعار", "", "إشعارات عبد"])[:3]
    sa = json.loads(sa_raw)
    creds = service_account.Credentials.from_service_account_info(
        sa, scopes=["https://www.googleapis.com/auth/firebase.messaging"]
    )
    creds.refresh(Request())
    project = sa["project_id"]
    resp = requests.post(
        f"https://fcm.googleapis.com/v1/projects/{project}/messages:send",
        headers={"Authorization": f"Bearer {creds.token}"},
        json={
            "message": {
                **target,
                # Data-only: no "notification" block (see docstring).
                "data": {
                    "source": source,
                    "title": title,
                    "body": body,
                    "message_id": uuid.uuid4().hex,
                },
                "android": {"priority": "high"},
            }
        },
        timeout=30,
    )
    print(f"fcm_mode:{mode} fcm_http:{resp.status_code}")
    return 0 if resp.status_code == 200 else 1


if __name__ == "__main__":
    raise SystemExit(main())
