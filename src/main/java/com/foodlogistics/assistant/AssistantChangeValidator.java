package com.foodlogistics.assistant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantChangeValidator {

    // TODO 2. validate(AssistantDraft draft, List<AssistantReq.FieldDto> fields)
    //  - key가 요청의 fields에 없으면 제외
    //  - options가 있는 칸인데 after가 선택지에 없으면 제외
    //  - type이 number인데 숫자가 아니거나, date인데 날짜가 아니면 제외
    //  - 비밀번호·결제 정보 입력란이면 제외
    //  - before는 해당 field의 value로 채움
    //  - 제외한 항목이 있으면 warning에 이유를 담음
    //  - 남은 변경이 하나도 없으면 CHANGE가 아니라 CLARIFY로 바꿈
}
