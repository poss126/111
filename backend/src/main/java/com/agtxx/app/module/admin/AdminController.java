package com.agtxx.app.module.admin;

import com.agtxx.app.common.Result;
import com.agtxx.app.domain.entity.AuditLog;
import com.agtxx.app.domain.entity.Merchant;
import com.agtxx.app.domain.entity.SysUser;
import com.agtxx.app.domain.entity.Terminal;
import com.agtxx.app.domain.mapper.AuditLogMapper;
import com.agtxx.app.domain.mapper.MerchantMapper;
import com.agtxx.app.domain.mapper.SysUserMapper;
import com.agtxx.app.domain.mapper.TerminalMapper;
import com.agtxx.app.module.audit.AuditService;
import com.agtxx.app.module.card.CardService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端。
 * 权限矩阵：商户与终端为 ADMIN；审计日志 ADMIN；卡冻结 ADMIN；财务可全局只读。
 * STUDENT 调用 /api/admin/** 必须返回 403（P0-1 验收项）。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final MerchantMapper merchantMapper;
    private final TerminalMapper terminalMapper;
    private final SysUserMapper userMapper;
    private final AuditLogMapper auditLogMapper;
    private final CardService cardService;
    private final AuditService auditService;

    public AdminController(MerchantMapper merchantMapper, TerminalMapper terminalMapper,
                           SysUserMapper userMapper, AuditLogMapper auditLogMapper,
                           CardService cardService, AuditService auditService) {
        this.merchantMapper = merchantMapper;
        this.terminalMapper = terminalMapper;
        this.userMapper = userMapper;
        this.auditLogMapper = auditLogMapper;
        this.cardService = cardService;
        this.auditService = auditService;
    }

    @GetMapping("/merchants")
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    public Result<List<Merchant>> merchants() {
        return Result.ok(merchantMapper.selectList(new LambdaQueryWrapper<Merchant>()
                .orderByAsc(Merchant::getId).last("LIMIT 200")));
    }

    @GetMapping("/terminals")
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    public Result<List<Terminal>> terminals() {
        return Result.ok(terminalMapper.selectList(new LambdaQueryWrapper<Terminal>()
                .orderByAsc(Terminal::getId).last("LIMIT 200")));
    }

    @GetMapping("/users")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Page<SysUser>> users(@RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        Page<SysUser> p = new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 100));
        return Result.ok(userMapper.selectPage(p, new LambdaQueryWrapper<SysUser>()
                .orderByAsc(SysUser::getId)));
    }

    @PostMapping("/cards/{cardNo}/freeze")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Void> freeze(@PathVariable String cardNo) {
        cardService.freeze(cardNo, true);
        auditService.record("CARD_FREEZE", "CARD", cardNo, "管理员冻结卡");
        return Result.ok(null);
    }

    @PostMapping("/cards/{cardNo}/unfreeze")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Void> unfreeze(@PathVariable String cardNo) {
        cardService.freeze(cardNo, false);
        auditService.record("CARD_UNFREEZE", "CARD", cardNo, "管理员解冻卡");
        return Result.ok(null);
    }

    @GetMapping("/audit-logs")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Page<AuditLog>> auditLogs(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        Page<AuditLog> p = new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 100));
        return Result.ok(auditLogMapper.selectPage(p, new LambdaQueryWrapper<AuditLog>()
                .orderByDesc(AuditLog::getId)));
    }
}