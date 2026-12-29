package com.fdtest.scheduler.instance;

import com.fasterxml.jackson.annotation.JsonProperty;

public record LaunchRequest(@JsonProperty("scene_id") String sceneId) {
}