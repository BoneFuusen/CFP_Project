#!/bin/sh
. "$(dirname "$0")/isolated.sh"
stack run --build --rm -T browser
