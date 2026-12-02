#!/bin/sh
# Builds the dongle hook and runs it in a wasmtime host like aa-proxy-rs does.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
(cd "$here/../dongle-hook" && cargo build --release --target wasm32-wasip2)
(cd "$here/hooktest" && cargo run --release -- "$here/../dongle-hook/target/wasm32-wasip2/release/mib2link.wasm" --age)
