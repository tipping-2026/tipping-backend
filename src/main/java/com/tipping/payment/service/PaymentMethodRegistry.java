package com.tipping.payment.service;

import com.tipping.global.exception.BusinessException;
import com.tipping.global.exception.CommonErrorCode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

// Spring이 PaymentMethod 구현체를 모두 넣어 준다. 호출하는 쪽은 레지스트리만 안다.
@Component
public class PaymentMethodRegistry {

    private final Map<String, PaymentMethod> methods;

    public PaymentMethodRegistry(List<PaymentMethod> paymentMethods) {
        this.methods = paymentMethods.stream().collect(Collectors.toMap(PaymentMethod::code, Function.identity()));
    }

    public PaymentMethod get(String code) {
        PaymentMethod method = methods.get(code);
        if (method == null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return method;
    }

    // 화면용 목록. 새 PaymentMethod 구현체를 추가하면 이 목록(과 API)이 코드 수정 없이 늘어난다.
    public List<PaymentMethod> all() {
        return methods.values().stream().sorted(Comparator.comparing(PaymentMethod::code)).toList();
    }
}
