#!/usr/bin/env bash
# Writes docs/data.md again after a change to Streams.kt.
cd "$(dirname "$0")/.." && ANIKI_WRITE_PAGES=1 gradle -q :core:test --tests '*theListOfStreamsMatchesItsPage'
