/**
 * 与原型 assets/app.js 的 MathPrep.toast 一致：底部居中、3.2 秒自动消失。
 */
export function toast(text: string) {
  let wrap = document.querySelector('.toast-wrap') as HTMLElement | null
  if (!wrap) {
    wrap = document.createElement('div')
    wrap.className = 'toast-wrap'
    wrap.setAttribute('role', 'status')
    wrap.setAttribute('aria-live', 'polite')
    document.body.append(wrap)
  }
  const item = document.createElement('div')
  item.className = 'toast'
  item.innerHTML =
    '<span style="font-size:15px;color:#8fd0c4">&#10003;</span><span></span>'
  const label = item.querySelectorAll('span')[1]
  if (label) {
    label.textContent = text
  }
  wrap.append(item)
  setTimeout(() => item.remove(), 3200)
}

/** 原型里存在、本期未实现的入口统一走这里 */
export function wip(name: string) {
  toast(`「${name}」建设中：按 docs/03-UI原型 实现后开放`)
}
