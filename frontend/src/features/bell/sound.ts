// 클릭에만 짧은 종소리를 냅니다. 소리 재생이 제한되어도 게임 입력은 계속 처리합니다.
export function playBellSound() {
  try {
    const audio = new AudioContext()
    const now = audio.currentTime
    for (const [index, frequency] of [880, 1760, 2640].entries()) {
      const tone = audio.createOscillator()
      const volume = audio.createGain()
      tone.frequency.value = frequency
      volume.gain.setValueAtTime(0.1 / (index + 1), now)
      volume.gain.exponentialRampToValueAtTime(0.001, now + 0.7)
      tone.connect(volume)
      volume.connect(audio.destination)
      tone.start(now)
      tone.stop(now + 0.75)
      if (index === 2) {
        tone.onended = () => {
          void audio.close().catch(() => {})
        }
      }
    }
    void audio.resume().catch(() => {
      void audio.close().catch(() => {})
    })
  } catch {
    /* 오디오를 지원하지 않는 브라우저에서는 화면의 입력 확인만 보여줍니다. */
  }
}
