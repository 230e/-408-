import katex from 'katex'

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

/**
 * 极简 LaTeX 渲染：把 $$...$$ / $...$ 片段交给 KaTeX，其余文本转义后按换行输出。
 * 题目里的图片用 markdown 语法 ![alt](url) 兜底转 <img>。
 */
export function renderLatex(input?: string | null): string {
  if (!input) {
    return ''
  }
  const source = String(input)
  let html = ''
  let index = 0
  // 单行与跨行 $...$ 都要匹配：题源里矩阵、多行推导的公式经常带换行
  const pattern = /\$\$([\s\S]+?)\$\$|\$([^$]+?)\$|\\\[([\s\S]+?)\\\]|\\\(([\s\S]+?)\\\)/g
  let match: RegExpExecArray | null

  while ((match = pattern.exec(source)) !== null) {
    html += inline(escapeHtml(source.slice(index, match.index)))
    const expression = (match[1] ?? match[2] ?? match[3] ?? match[4] ?? '').trim()
    try {
      html += katex.renderToString(expression, {
        throwOnError: false,
        displayMode: match[1] != null || match[3] != null,
        output: 'html'
      })
    } catch {
      html += escapeHtml(match[0])
    }
    index = match.index + match[0].length
  }
  html += inline(escapeHtml(source.slice(index)))
  return html
}

function inline(text: string): string {
  return text
    .replace(/!\[([^\]]*)\]\(([^)]+)\)/g, '<img alt="$1" src="$2" />')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/\n/g, '<br />')
}
