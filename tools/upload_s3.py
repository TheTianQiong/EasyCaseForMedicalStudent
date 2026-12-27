import datetime
import hashlib
import hmac
import http.client
import os
import pathlib
import sys
import urllib.parse

ENDPOINT = "s3.bitiful.net"
BUCKET = "software-release"
REGION = "cn-east-1"
PREFIX = "easycase/"

AK = os.environ["S3_AK"]
SK = os.environ["S3_SK"]


def sign(method, uri, query, payload_hash, extra_headers=None):
    now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    date = now[:8]
    headers = {
        "host": ENDPOINT,
        "x-amz-content-sha256": payload_hash,
        "x-amz-date": now,
    }
    if extra_headers:
        headers.update(extra_headers)
    names = sorted(headers)
    canonical_headers = "".join(f"{n}:{headers[n]}\n" for n in names)
    signed = ";".join(names)
    canonical_request = "\n".join(
        [method, uri, query, canonical_headers, signed, payload_hash]
    )
    scope = f"{date}/{REGION}/s3/aws4_request"
    string_to_sign = "\n".join(
        [
            "AWS4-HMAC-SHA256",
            now,
            scope,
            hashlib.sha256(canonical_request.encode()).hexdigest(),
        ]
    )

    def h(key, msg):
        return hmac.new(key, msg.encode(), hashlib.sha256).digest()

    key = h(h(h(h(("AWS4" + SK).encode(), date), REGION), "s3"), "aws4_request")
    sig = hmac.new(key, string_to_sign.encode(), hashlib.sha256).hexdigest()
    headers["authorization"] = (
        f"AWS4-HMAC-SHA256 Credential={AK}/{scope}, "
        f"SignedHeaders={signed}, Signature={sig}"
    )
    return headers


def put_file(path: pathlib.Path, name: str):
    data = path.read_bytes()
    digest = hashlib.sha256(data).hexdigest()
    uri = "/" + BUCKET + "/" + urllib.parse.quote(PREFIX + name, safe="/-_.~")
    headers = sign(
        "PUT",
        uri,
        "",
        digest,
        {"content-length": str(len(data)), "content-type": "application/octet-stream"},
    )
    conn = http.client.HTTPSConnection(ENDPOINT, timeout=900)
    conn.request("PUT", uri, body=data, headers=headers)
    resp = conn.getresponse()
    body = resp.read(200).decode("utf-8", "replace")
    print(f"{name}: HTTP {resp.status} {resp.getheader('ETag') or ''} {body[:120]}", flush=True)
    return resp.status, len(data), digest


if __name__ == "__main__":
    args = sys.argv[1:]
    if len(args) % 2 != 0:
        raise SystemExit("need pairs: <local> <remote> ...")
    for i in range(0, len(args), 2):
        put_file(pathlib.Path(args[i]), args[i + 1])
