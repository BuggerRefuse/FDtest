package com.fdtest.scheduler.docker;

public record CommandResult(int exitCode, String output, boolean timedOut) {
}