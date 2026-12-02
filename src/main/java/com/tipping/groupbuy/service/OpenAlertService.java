package com.tipping.groupbuy.service;

import com.tipping.auth.repository.AccountRepository;
import com.tipping.global.exception.BusinessException;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.groupbuy.repository.OpenAlertSubscriptionRepository;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

// 오픈 알림 신청 (U-05): 신청·취소는 멱등이다. 오픈 전 공구에만 신청할 수 있다.
@Service
@RequiredArgsConstructor
public class OpenAlertService {

    private final GroupBuyRepository groupBuyRepository;
    private final OpenAlertSubscriptionRepository subscriptionRepository;
    private final AccountRepository accountRepository;
    private final TransactionTemplate transactionTemplate;

    public void subscribe(Long accountId, Long groupBuyId) {
        try {
            transactionTemplate.executeWithoutResult(tx -> {
                GroupBuy groupBuy = groupBuyRepository.findById(groupBuyId)
                        .orElseThrow(() -> new BusinessException(GroupBuyErrorCode.GROUPBUY_NOT_FOUND));
                if (!LocalDateTime.now().isBefore(groupBuy.getOpenAt())) {
                    throw new BusinessException(GroupBuyErrorCode.OPEN_ALERT_NOT_ALLOWED);
                }
                if (!subscriptionRepository.existsByGroupBuyIdAndAccountId(groupBuyId, accountId)) {
                    subscriptionRepository.save(groupBuy.subscribeOpenAlert(accountRepository.getReferenceById(accountId)));
                }
            });
        } catch (DataIntegrityViolationException e) {
            // 동시에 같은 신청이 들어왔다: 이미 신청된 것이다
        }
    }

    public void unsubscribe(Long accountId, Long groupBuyId) {
        transactionTemplate.executeWithoutResult(tx -> subscriptionRepository.deleteByGroupBuyIdAndAccountId(groupBuyId, accountId));
    }

    public boolean isSubscribed(Long accountId, Long groupBuyId) {
        return subscriptionRepository.existsByGroupBuyIdAndAccountId(groupBuyId, accountId);
    }
}
