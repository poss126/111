package com.agtxx.app.module.recon;

import com.agtxx.app.common.BizException;
import com.agtxx.app.common.Result;
import com.agtxx.app.domain.entity.ReconBatch;
import com.agtxx.app.domain.entity.ReconDiff;
import com.agtxx.app.domain.mapper.ReconBatchMapper;
import com.agtxx.app.domain.mapper.ReconDiffMapper;
import com.agtxx.app.module.audit.AuditService;
import com.agtxx.app.security.FixSwitch;
import com.agtxx.app.security.RoleGuard;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/finance")
public class ReconController {

    private final ReconService reconService;
    private final ReconDiffMapper diffMapper;
    private final ReconBatchMapper batchMapper;
    private final AuditService auditService;
    private final FixSwitch fix;

    public ReconController(ReconService reconService, ReconDiffMapper diffMapper,
                           ReconBatchMapper batchMapper, AuditService auditService, FixSwitch fix) {
        this.reconService = reconService;
        this.diffMapper = diffMapper;
        this.batchMapper = batchMapper;
        this.auditService = auditService;
        this.fix = fix;
    }

    public record ImportReq(String channelCode, String bizDate) {
    }

    /** 导入对账文件：仅 FINANCE */
    @PostMapping("/recon/import")
    @PreAuthorize("hasRole('FINANCE')")
    public Result<Map<String, Object>> importFile(@RequestBody ImportReq req) {
        if (req == null || req.bizDate() == null) {
            throw new BizException(400, "bizDate 不能为空（yyyy-MM-dd）");
        }
        return Result.ok(reconService.importAndMatch(req.channelCode(),
                LocalDate.parse(req.bizDate())));
    }

    @GetMapping("/recon/batches")
    @PreAuthorize("hasAnyRole('FINANCE','ADMIN')")
    public Result<List<ReconBatch>> batches(@RequestParam(defaultValue = "20") int limit) {
        return Result.ok(reconService.listBatches(limit));
    }

    @GetMapping("/recon/diffs")
    @PreAuthorize("hasAnyRole('FINANCE','ADMIN')")
    public Result<List<ReconDiff>> diffs(@RequestParam(required = false) String batchNo,
                                         @RequestParam(required = false) String diffType,
                                         @RequestParam(defaultValue = "100") int limit) {
        return Result.ok(reconService.listDiffs(batchNo, diffType, limit));
    }

    public record HandleReq(String handleType, String remark) {
    }

    /**
     * 差错处理（补单 / 冲正 / 挂账 / 关闭）。
     *
     * V6：vuln 版不加角色校验，MERCHANT 也能调用；fixed 版要求 FINANCE。
     */
    @PostMapping("/recon/diffs/{id}/close")
    public Result<Map<String, Object>> closeDiff(@PathVariable Long id,
                                                 @RequestBody(required = false) HandleReq req) {
        if (fix.on("V6")) {
            RoleGuard.requireAny("FINANCE");
        }
        ReconDiff diff = diffMapper.selectById(id);
        if (diff == null) {
            throw new BizException(404, "差错单不存在");
        }
        if ("CLOSED".equals(diff.getStatus())) {
            throw new BizException(409, "差错单已关闭");
        }
        ReconBatch batch = batchMapper.selectOne(new LambdaQueryWrapper<ReconBatch>()
                .eq(ReconBatch::getBatchNo, diff.getBatchNo()));
        if (batch != null && "CLOSED".equals(batch.getStatus())) {
            throw new BizException(409, "所属批次已封账，不允许再处理");
        }

        String handleType = req == null || req.handleType() == null || req.handleType().isBlank()
                ? "CLOSE" : req.handleType().trim().toUpperCase();
        if (!List.of("SUPPLEMENT", "REVERSE", "HANG", "CLOSE").contains(handleType)) {
            throw new BizException(400, "处理方式不合法：" + handleType);
        }

        ReconDiff update = new ReconDiff();
        update.setId(diff.getId());
        update.setStatus("CLOSED");
        update.setHandleType(handleType);
        update.setHandledAt(LocalDateTime.now());
        update.setRemark(req == null ? null : req.remark());
        diffMapper.updateById(update);

        auditService.record("DIFF_CLOSE", "RECON_DIFF", String.valueOf(id),
                "处理方式=" + handleType + "，备注=" + (req == null ? "" : req.remark()));

        return Result.ok(Map.of("id", id, "status", "CLOSED", "handleType", handleType));
    }

    /** 试算平衡：借贷差额应全为 0 */
    @GetMapping("/trial-balance")
    @PreAuthorize("hasAnyRole('FINANCE','ADMIN')")
    public Result<List<Map<String, Object>>> trialBalance() {
        return Result.ok(reconService.trialBalance());
    }
}