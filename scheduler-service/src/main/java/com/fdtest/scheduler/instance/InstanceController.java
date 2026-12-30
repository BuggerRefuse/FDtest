package com.fdtest.scheduler.instance;

import com.fdtest.scheduler.auth.Actor;
import com.fdtest.scheduler.auth.ActorResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/instances")
public class InstanceController {

    private final InstanceService instanceService;
    private final ActorResolver actorResolver;

    public InstanceController(InstanceService instanceService, ActorResolver actorResolver) {
        this.instanceService = instanceService;
        this.actorResolver = actorResolver;
    }

    @PostMapping
    public SchedulerInstanceView create(@RequestBody(required = false) LaunchRequest request,
                                        HttpServletRequest servletRequest) {
        Actor actor = actorResolver.resolve(servletRequest);
        return instanceService.create(actor, request);
    }

    @GetMapping
    public List<SchedulerInstanceView> list(HttpServletRequest servletRequest) {
        Actor actor = actorResolver.resolve(servletRequest);
        return instanceService.list(actor);
    }

    @GetMapping("/stats")
    public Map<String, Object> stats(HttpServletRequest servletRequest) {
        Actor actor = actorResolver.resolve(servletRequest);
        return instanceService.stats(actor);
    }

    @GetMapping("/{instanceId}")
    public SchedulerInstanceView get(@PathVariable String instanceId, HttpServletRequest servletRequest) {
        Actor actor = actorResolver.resolve(servletRequest);
        return instanceService.get(actor, instanceId);
    }

    @DeleteMapping("/{instanceId}")
    public ResponseEntity<Void> delete(@PathVariable String instanceId, HttpServletRequest servletRequest) {
        Actor actor = actorResolver.resolve(servletRequest);
        instanceService.delete(actor, instanceId);
        return ResponseEntity.noContent().build();
    }
}