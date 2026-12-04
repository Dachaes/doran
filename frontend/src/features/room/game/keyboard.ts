// 키 입력을 게임 조작으로 가로채면 안 되는 대상인지 확인합니다. 키보드로 조작하는 게임(뱀 대결·점프 업·스택 타워)이 함께 씁니다.
// - 입력란에 글자를 쓰는 중: 방향키·WASD·스페이스가 글자 입력과 커서 이동에 쓰여야 합니다.
// - 기권·나가기 확인창(dialog)이 떠 있음: showModal은 포커스를 창 안에 가두므로, 이벤트 대상이 창 안에 있는지로 확인합니다.
export const isTypingOrInDialog = (target: EventTarget | null) =>
  target instanceof HTMLElement &&
  (target.isContentEditable ||
    ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName) ||
    target.closest('dialog') !== null)
