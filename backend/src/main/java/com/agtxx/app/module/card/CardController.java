package com.agtxx.app.module.card;

import com.agtxx.app.common.Result;
import com.agtxx.app.domain.entity.CardAccount;
import com.agtxx.app.domain.entity.CardTransaction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/cards")
public class CardController {

    private final CardService cardService;

    public CardController(CardService cardService) {
        this.cardService = cardService;
    }

    public record OpenRequest(String cardNo) {
    }

    @GetMapping
    public Result<List<CardAccount>> mine() {
        return Result.ok(cardService.listMine());
    }

    @PostMapping("/open")
    public Result<CardAccount> open(@RequestBody(required = false) OpenRequest body) {
        return Result.ok(cardService.open(body == null ? null : body.cardNo()));
    }

    @GetMapping("/{cardNo}/balance")
    public Result<Map<String, Object>> balance(@PathVariable String cardNo) {
        CardAccount card = cardService.requireOwned(cardNo);
        return Result.ok(Map.of(
                "cardNo", card.getCardNo(),
                "status", card.getStatus(),
                "balanceCent", card.getBalanceCent(),
                "balanceYuan", String.format("%.2f", card.getBalanceCent() / 100.0),
                "openingBalanceCent", card.getOpeningBalanceCent()));
    }

    @GetMapping("/{cardNo}/ledger")
    public Result<Map<String, Object>> ledger(@PathVariable String cardNo,
                                              @RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        Page<CardTransaction> p = cardService.ledger(cardNo, page, size);
        return Result.ok(Map.of(
                "total", p.getTotal(),
                "page", p.getCurrent(),
                "size", p.getSize(),
                "records", p.getRecords().stream().map(t -> Map.of(
                        "txnNo", t.getTxnNo(),
                        "txnType", t.getTxnType(),
                        "amountCent", t.getAmountCent(),
                        "amountYuan", String.format("%.2f", t.getAmountCent() / 100.0),
                        "balanceAfterCent", t.getBalanceAfterCent(),
                        "bizDate", t.getBizDate().toString(),
                        "createdAt", t.getCreatedAt().toString(),
                        "remark", t.getRemark() == null ? "" : t.getRemark())).toList()));
    }

    @PostMapping("/{cardNo}/report-lost")
    public Result<Void> reportLost(@PathVariable String cardNo) {
        cardService.reportLost(cardNo);
        return Result.ok(null);
    }
}