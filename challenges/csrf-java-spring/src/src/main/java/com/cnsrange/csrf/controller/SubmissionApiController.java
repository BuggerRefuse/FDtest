package com.cnsrange.csrf.controller;

import com.cnsrange.csrf.model.Submission;
import com.cnsrange.csrf.service.FlagStore;
import com.cnsrange.csrf.service.SettingsService;
import com.cnsrange.csrf.service.SubmissionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 面向普通用户的反馈提交、处理进度和公开公告接口。 */
@RestController
@RequestMapping("/api")
public class SubmissionApiController {

    private final SubmissionService submissions;
    private final SettingsService settings;
    private final FlagStore flagStore;

    public SubmissionApiController(SubmissionService submissions,
                                   SettingsService settings,
                                   FlagStore flagStore) {
        this.submissions = submissions;
        this.settings = settings;
        this.flagStore = flagStore;
    }

    @PostMapping("/submissions")
    public ResponseEntity<Map<String, Object>> create(@RequestBody(required = false) Map<String, Object> payload,
                                                      HttpServletRequest request) {
        if (payload == null) {
            return noStore(HttpStatus.BAD_REQUEST, Map.of("ok", false, "error", "请填写反馈内容"));
        }
        Object rawTitle = payload.get("title");
        Object rawContent = payload.get("content");
        String title = rawTitle instanceof String value ? value : null;
        String content = rawContent instanceof String value ? value : null;
        try {
            Submission created = submissions.create(title, content, request.getRemoteAddr());
            return noStore(HttpStatus.ACCEPTED, submissions.toStatus(created));
        } catch (SubmissionService.RejectedException | SubmissionService.QueueFullException
                 | SubmissionService.RateLimitedException e) {
            return noStore(HttpStatus.BAD_REQUEST, Map.of("ok", false, "error", e.getMessage()));
        }
    }

    @GetMapping("/submissions/{id}")
    public ResponseEntity<Map<String, Object>> status(@PathVariable String id) {
        Submission submission = submissions.find(id);
        if (submission == null) {
            return noStore(HttpStatus.NOT_FOUND, Map.of("ok", false, "error", "反馈记录不存在"));
        }
        return noStore(HttpStatus.OK, submissions.toStatus(submission));
    }

    /**
     * 公告只有在管理员状态被改变后才公开；攻击者不能通过正常的读取流程提前得到 Flag。
     */
    @GetMapping("/public/flag")
    public ResponseEntity<Map<String, Object>> publicFlag() {
        if (!settings.isPublicFlag()) {
            return noStore(HttpStatus.NOT_FOUND, Map.of("published", false, "error", "公告尚未公开"));
        }
        return noStore(HttpStatus.OK, Map.of("published", true, "flag", flagStore.revealOnlyWhenPublic()));
    }

    private static ResponseEntity<Map<String, Object>> noStore(HttpStatus status, Map<String, Object> body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }
}
