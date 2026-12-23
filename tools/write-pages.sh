#!/usr/bin/env bash
# Writes docs/data.md and both lists of doors again after a change to Streams.kt or Doors.kt.
cd "$(dirname "$0")/.." && ANIKI_WRITE_PAGES=1 gradle -q :core:test --tests '*MatchesItsPage'
