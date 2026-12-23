package com.css.agent.action.payload;

import com.css.schedule.dto.ScheduleChangeRequest;

import java.util.ArrayList;
import java.util.List;

public record ScheduleSavePayload(Long subjectId, String month, List<Change> changes) {

    public record Change(String clientId, String type, Long studentId, String date, Long slotId, Long lessonId,
                         String toDate, Long toSlotId, Long originLessonId) {
        public ScheduleChangeRequest toRequest() {
            return new ScheduleChangeRequest(clientId, type, studentId, date, slotId, lessonId, toDate, toSlotId,
                    originLessonId);
        }
    }

    public List<ScheduleChangeRequest> toRequests() {
        List<ScheduleChangeRequest> list = new ArrayList<>();
        if (changes != null) {
            for (Change change : changes) {
                list.add(change.toRequest());
            }
        }
        return list;
    }
}
