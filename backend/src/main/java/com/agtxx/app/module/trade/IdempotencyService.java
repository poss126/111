package com.agtxx.app.module.trade;

import com.agtxx.app.common.BizException;
import com.agtxx.app.domain.entity.IdempotencyRecord;
import com.agtxx.app.domain.mapper.IdempotencyRecordMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.agtxx.app.support.HmacUtil;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 幂等：唯一索引 (biz_type, biz_no) + DuplicateKeyException 捕获。
 * 相同 bizNo + 相同 requestHash -> 返回首次响应快照；
 * 相同 bizNo + 不同 requestHash -> 409。
 * 不依赖"先查订单状态再决定"，唯一约束才是权威。
 */
@Service
public class IdempotencyService {

    private final IdempotencyRecordMapper mapper;

    public IdempotencyService(IdempotencyRecordMapper mapper) {
        this.mapper = mapper;
    }

    public record Reservation(boolean firstTime, String snapshot) {
    }

    /**
     * 占位：首次请求返回 firstTime=true；重复请求返回快照。
     */
    public Reservation begin(String bizType, String bizNo, String canonicalRequest) {
        String hash = HmacUtil.sha256Hex(canonicalRequest == null ? "" : canonicalRequest);
        IdempotencyRecord record = new IdempotencyRecord();
        record.setBizType(bizType);
        record.setBizNo(bizNo);
        record.setRequestHash(hash);
        try {
            mapper.insert(record);
            return new Reservation(true, null);
        } catch (DuplicateKeyException e) {
            IdempotencyRecord existing = mapper.selectOne(new LambdaQueryWrapper<IdempotencyRecord>()
                    .eq(IdempotencyRecord::getBizType, bizType)
                    .eq(IdempotencyRecord::getBizNo, bizNo));
            if (existing == null) {
                // 并发下记录被回滚，重试即可
                throw new BizException(409, "请求处理中，请稍后重试");
            }
            if (!HmacUtil.constantTimeEquals(existing.getRequestHash(), hash)) {
                throw new BizException(409, "同一业务号但请求内容不一致");
            }
            if (existing.getResponseSnapshot() == null) {
                throw new BizException(409, "请求处理中，请稍后重试");
            }
            return new Reservation(false, existing.getResponseSnapshot());
        }
    }

    /** 记录首次响应快照，供后续重复请求原样返回 */
    public void complete(String bizType, String bizNo, String responseSnapshot) {
        IdempotencyRecord update = new IdempotencyRecord();
        update.setResponseSnapshot(responseSnapshot);
        mapper.update(update, new LambdaQueryWrapper<IdempotencyRecord>()
                .eq(IdempotencyRecord::getBizType, bizType)
                .eq(IdempotencyRecord::getBizNo, bizNo));
    }
}