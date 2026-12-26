import { computed, ref, watch } from 'vue';
import {
  addIssue as addIssueToState,
  loadStudent,
  planFor,
  recordAnswer as recordAnswerInState,
  recordProbe as recordProbeInState,
  resetStudent,
  saveStudent,
  type StudentState,
} from '@/lib/student';

/** 学习档案：dongjian.student.v2 的读取、持久化和证据更新都从这里走。 */
export function useStudentStore() {
  const state = ref<StudentState>(loadStudent());

  watch(
    state,
    (next) => {
      saveStudent(next);
    },
    { deep: true },
  );

  const plan = computed(() => planFor(state.value));

  function addIssue(nodeId: string, errorType: string) {
    state.value = addIssueToState(state.value, nodeId, errorType);
  }

  function recordAnswer(nodeId: string, correct: boolean, errorType?: string) {
    state.value = recordAnswerInState(state.value, nodeId, correct, errorType);
  }

  function recordProbe(nodeId: string, picked: string, answer: string, correct: boolean, errorType: string) {
    state.value = recordProbeInState(state.value, nodeId, picked, answer, correct, errorType);
  }

  function reset() {
    state.value = resetStudent();
  }

  return { state, plan, addIssue, recordAnswer, recordProbe, reset };
}
