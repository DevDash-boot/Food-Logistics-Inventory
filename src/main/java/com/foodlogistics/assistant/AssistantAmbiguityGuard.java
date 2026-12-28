package com.foodlogistics.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// 이름이 비슷한 입력란(입고 수량, 출고 수량)을 모델이 임의로 고르지 못하게 막는다. 되묻기를 모델에 맡기면 지켜지지 않을 때가 있다
final class AssistantAmbiguityGuard {

    private static final List<String> ALL_WORDS = List.of("둘다", "모두", "전부");
    private static final List<String> NEGATIVE_WORDS = List.of("아니", "아님", "안돼", "안바", "하지마", "제외");

    // 바꿔 달라는 말의 숫자 값
    private static final Pattern REQUESTED_VALUE = Pattern.compile(
            "(?<![\\w.-])(\\d+(?:\\.\\d+)?)\\s*개?\\s*(?:으로|로)\\s*(?:바꿔|바꾸|변경|수정|설정|해|넣어|입력)");

    private AssistantAmbiguityGuard() {
    }

    // 대상이 모호하면 되묻기로 바꾸고, 한쪽만 말했으면 그 입력란의 변경안만 남긴다
    static AssistantRes.MessageDto apply(AssistantRes.MessageDto res, String message, List<AssistantReq.FieldDto> fields) {
        if (res.getType() != AssistantResponseType.CHANGE) {
            return res;
        }
        String text = normalize(message);
        if (ALL_WORDS.stream().anyMatch(text::contains)) {
            return res;
        }
        List<AssistantRes.ChangeDto> kept = new ArrayList<>();
        for (AssistantRes.ChangeDto change : res.getChanges()) {
            AssistantReq.FieldDto field = fields.stream()
                    .filter(f -> f.fieldId().equals(change.getFieldId()))
                    .findFirst().orElseThrow();
            List<AssistantReq.FieldDto> group = fields.stream()
                    .filter(f -> lastWord(f.label()).equals(lastWord(field.label())))
                    .toList();
            if (group.size() < 2) {
                kept.add(change);
                continue;
            }
            List<AssistantReq.FieldDto> mentioned = group.stream()
                    .filter(f -> isMentioned(f, group, text))
                    .toList();
            if (mentioned.contains(field)) {
                kept.add(change);
            } else if (mentioned.isEmpty()) {
                long proposed = res.getChanges().stream()
                        .filter(c -> group.stream().anyMatch(f -> f.fieldId().equals(c.getFieldId())))
                        .count();
                if (proposed > 1 || text.contains(normalize(lastWord(field.label())))) {
                    return clarify(res, group);
                }
                kept.add(change);
            }
        }
        if (kept.isEmpty()) {
            return res;
        }
        return new AssistantRes.MessageDto(res.getConversationId(), res.getType(), kept,
                res.getAnswer(), res.getSources(), res.getWarning());
    }

    // 되물은 뒤의 답이 후보 중 정확히 한 입력란을 가리키면 그 입력란을 돌려준다. "입고 말고 출고"는 말고 뒤를 본다
    static AssistantReq.FieldDto pick(String message, List<AssistantReq.FieldDto> candidates) {
        List<AssistantReq.FieldDto> worded = withAllWords(message, candidates);
        if (worded.size() == 1) {
            return worded.get(0);
        }
        if (!isShortReply(message, candidates) || rejects(message, candidates)) {
            return null;
        }
        List<AssistantReq.FieldDto> mentioned = mentionedIn(chosenPart(message), candidates);
        return mentioned.size() == 1 ? mentioned.get(0) : null;
    }

    // "입고 말고", "입고 아니야"처럼 입력란을 말했지만 고르지 않은 답인지 본다
    static boolean rejects(String message, List<AssistantReq.FieldDto> candidates) {
        if (!isShortReply(message, candidates) || mentionedIn(normalize(message), candidates).isEmpty()) {
            return false;
        }
        String chosen = chosenPart(message);
        return mentionedIn(chosen, candidates).isEmpty()
                || NEGATIVE_WORDS.stream().anyMatch(chosen::contains);
    }

    // 지시에 있는 값이 하나일 때의 그 값
    static String requestedValue(String message) {
        Matcher matcher = REQUESTED_VALUE.matcher(message);
        if (!matcher.find()) {
            return null;
        }
        String value = matcher.group(1);
        return matcher.find() ? null : value;
    }

    // 답의 모든 단어를 이름에 가진 입력란
    private static List<AssistantReq.FieldDto> withAllWords(String message, List<AssistantReq.FieldDto> candidates) {
        List<String> words = List.of(message.trim().split("\\s+"));
        return candidates.stream()
                .filter(f -> List.of(f.label().trim().split("\\s+")).containsAll(words))
                .toList();
    }

    // 후보 이름의 앞말을 뺀 길이와 숫자 검사
    private static boolean isShortReply(String message, List<AssistantReq.FieldDto> candidates) {
        String text = normalize(message);
        for (AssistantReq.FieldDto field : candidates) {
            String label = normalize(field.label());
            String qualifier = label.substring(0, label.length() - normalize(lastWord(field.label())).length());
            if (!qualifier.isEmpty()) {
                text = text.replace(qualifier, "");
            }
        }
        return text.length() <= 15 && text.chars().noneMatch(Character::isDigit);
    }

    private static String chosenPart(String message) {
        String[] parts = normalize(message).replaceFirst("^(아니요|아니)", "").split("말고|빼고|아니고", -1);
        return parts[parts.length - 1];
    }

    private static List<AssistantReq.FieldDto> mentionedIn(String text, List<AssistantReq.FieldDto> candidates) {
        return candidates.stream()
                .filter(f -> isMentioned(f, candidates, text))
                .toList();
    }

    // 이름 전체를 말했거나, 그 입력란만 가진 앞말(입고, 출고)을 말했는지 본다
    private static boolean isMentioned(AssistantReq.FieldDto field, List<AssistantReq.FieldDto> group, String text) {
        String label = normalize(field.label());
        String last = normalize(lastWord(field.label()));
        if (!label.equals(last) && text.contains(label)) {
            return true;
        }
        String qualifier = label.substring(0, label.length() - last.length());
        long owners = group.stream().filter(f -> normalize(f.label()).equals(label)).count();
        return !qualifier.isEmpty() && owners == 1 && text.contains(qualifier);
    }

    private static AssistantRes.MessageDto clarify(AssistantRes.MessageDto res, List<AssistantReq.FieldDto> group) {
        String names = group.stream()
                .map(f -> "‘" + f.label() + "’")
                .distinct()
                .collect(Collectors.joining(", "));
        return new AssistantRes.MessageDto(res.getConversationId(), AssistantResponseType.CLARIFY, List.of(),
                names + " 중 어느 입력란을 바꿀까요?", List.of(), null);
    }

    private static String lastWord(String label) {
        String[] words = label.trim().split("\\s+");
        return words[words.length - 1];
    }

    private static String normalize(String text) {
        return text.replaceAll("\\s", "");
    }
}
