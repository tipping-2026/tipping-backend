package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.tipping.auth.entity.Account;
import com.tipping.global.exception.BusinessException;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.service.GroupBuyService;
import com.tipping.itemtype.dto.InputField;
import com.tipping.itemtype.service.ItemType;
import com.tipping.itemtype.service.ItemTypeRegistry;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.repository.FollowUpRecordRepository;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

// 물품 종류 계약 테스트 (QA-1 04-1 검증 3·4). 레지스트리가 가진 **모든** ItemType 빈을 돈다.
// 새 물품 종류는 이 파일을 고치지 않아도 자동으로 이 계약을 받는다.
// 계약: 코드·이름이 비어 있지 않고 유일 / 입력 항목 정의대로 검사(누가 입력하는지로 나눔) / 확정 후 안내(afterConfirm)는 한 번만
class ItemTypeContractTest extends PaymentTestBase {

    private static final Set<String> INPUT_BY = Set.of("ADMIN", "PARTICIPANT");

    @Autowired ItemTypeRegistry registry;
    @Autowired GroupBuyService groupBuyService;
    @Autowired FollowUpRecordRepository followUpRecordRepository;

    // 항목 정의에 맞는 값 (SELECT는 첫 선택지)
    private static String validValue(InputField f) {
        if (f.options() != null && !f.options().isEmpty()) {
            return f.options().get(0);
        }
        return switch (String.valueOf(f.format())) {
            case "NUMBER" -> "1";
            case "DATETIME" -> "2026-12-31T19:00:00";
            default -> "값";
        };
    }

    private static Map<String, String> validValues(ItemType type, String inputBy) {
        Map<String, String> values = new HashMap<>();
        for (InputField f : type.inputFields()) {
            if (inputBy.equals(f.inputBy())) {
                values.put(f.name(), validValue(f));
            }
        }
        return values;
    }

    private static List<InputField> fields(ItemType type, String inputBy) {
        return type.inputFields().stream().filter(f -> inputBy.equals(f.inputBy())).toList();
    }

    @Test
    void registryHasTypesWithUniqueNonBlankCodesAndNames() {
        List<ItemType> all = registry.all();
        assertThat(all).isNotEmpty();
        assertThat(all).allSatisfy(t -> {
            assertThat(t.code()).isNotBlank();
            assertThat(t.name()).isNotBlank();
            assertThat(registry.get(t.code())).isSameAs(t);
        });
        assertThat(new HashSet<>(all.stream().map(ItemType::code).toList())).hasSameSizeAs(all);
    }

    @Test
    void catalogApiListsExactlyTheRegisteredTypesWithTheirInputFields() throws Exception {
        List<ItemType> all = registry.all();
        ResultActions response = mvc.perform(get("/api/item-types"))
                .andExpect(jsonPath("$.data.length()").value(all.size()));
        for (int i = 0; i < all.size(); i++) {
            response.andExpect(jsonPath("$.data[" + i + "].code").value(all.get(i).code()))
                    .andExpect(jsonPath("$.data[" + i + "].name").value(all.get(i).name()))
                    .andExpect(jsonPath("$.data[" + i + "].inputFields.length()").value(all.get(i).inputFields().size()));
        }
    }

    @TestFactory
    Stream<DynamicTest> inputFieldDefinitionsAreWellFormed() {
        return registry.all().stream().map(t -> DynamicTest.dynamicTest(t.code() + " 입력 항목 정의", () -> {
            Set<String> names = new HashSet<>();
            for (InputField f : t.inputFields()) {
                assertThat(f.name()).isNotBlank();
                assertThat(f.label()).as("항목 라벨(한글 표시 이름) " + f.name()).isNotBlank();
                assertThat(names.add(f.name())).as("항목 이름 중복 " + f.name()).isTrue();
                assertThat(INPUT_BY).contains(f.inputBy());
                assertThat(f.format()).isNotBlank();
                if ("SELECT".equals(f.format())) {
                    assertThat(f.options()).isNotEmpty();
                }
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> validateInputFollowsTheDefinition() {
        return registry.all().stream().flatMap(t -> Stream.of("ADMIN", "PARTICIPANT").map(inputBy -> DynamicTest.dynamicTest(
                t.code() + " " + inputBy + " 입력 검사", () -> {
                    boolean admin = inputBy.equals("ADMIN");
                    java.util.function.Consumer<Map<String, String>> check = values -> {
                        if (admin) {
                            t.validateInput(values);
                        } else {
                            t.validateParticipantInput(values);
                        }
                    };
                    // 정의에 맞는 값은 통과한다
                    check.accept(validValues(t, inputBy));
                    for (InputField f : fields(t, inputBy)) {
                        if (f.required()) {
                            // 필수 항목이 비면 거절
                            Map<String, String> missing = validValues(t, inputBy);
                            missing.remove(f.name());
                            assertThatThrownBy(() -> check.accept(missing)).isInstanceOf(BusinessException.class);
                            Map<String, String> blank = validValues(t, inputBy);
                            blank.put(f.name(), " ");
                            assertThatThrownBy(() -> check.accept(blank)).isInstanceOf(BusinessException.class);
                        }
                        if (f.options() != null && !f.options().isEmpty()) {
                            // 선택지에 없는 값은 거절
                            Map<String, String> wrong = validValues(t, inputBy);
                            wrong.put(f.name(), "선택지에-없는-값");
                            assertThatThrownBy(() -> check.accept(wrong)).isInstanceOf(BusinessException.class);
                        }
                    }
                    if (fields(t, inputBy).stream().noneMatch(InputField::required)) {
                        check.accept(null);   // 필수가 없으면 값이 없어도 통과
                    }
                    // 다른 쪽(누가 입력하는 항목이 아닌 쪽)의 필수 항목은 이 검사에서 보지 않는다
                    String other = admin ? "PARTICIPANT" : "ADMIN";
                    if (fields(t, other).stream().anyMatch(InputField::required)) {
                        check.accept(validValues(t, inputBy));
                    }
                })));
    }

    @TestFactory
    Stream<DynamicTest> afterConfirmRunsOnlyOnce() {
        return registry.all().stream().map(t -> DynamicTest.dynamicTest(t.code() + " 확정 후 안내는 한 번만", () -> {
            resetWorld();
            LocalDateTime open = LocalDateTime.now().minusMinutes(1);
            GroupBuy g = groupBuyRepository.save(GroupBuy.create(new GroupBuyCreateRequest("종류 계약 공구", "설명", 10000,
                    t.code(), 1, 5, open, open.plusDays(7), validValues(t, "ADMIN"))));
            Account a = account();
            Participation p = join(a, g);
            assertThat(p).isNotNull();

            groupBuyService.confirmFollowUp(p.getId());
            groupBuyService.confirmFollowUp(p.getId());
            groupBuyService.confirmFollowUp(p.getId());

            assertThat(followUpRecordRepository.findAll()).hasSize(1).allSatisfy(r -> {
                assertThat(r.getItemTypeCode()).isEqualTo(t.code());
                assertThat(r.getStatus()).isEqualTo("DONE");
            });
        }));
    }
}
