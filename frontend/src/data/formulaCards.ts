export interface FormulaCard {
  id: string
  cat: string
  exams: string[]
  title: string
  path: string
  formulas: string[]
  note: string
  keywords: string
  refs: { label: string; to: string }[]
  copyLatex: string
}

export const FORMULA_CARDS: FormulaCard[] = [
  {
    id: 'f-taylor',
    cat: 'limit',
    exams: ['数一', '数二', '数三'],
    title: '泰勒公式（带佩亚诺余项）',
    path: '考研数学 / 高等数学 / 极限 / 泰勒展开',
    formulas: [
      'e^{x}=1+x+\\frac{x^{2}}{2!}+\\frac{x^{3}}{3!}+o(x^{3})',
      '\\sin x=x-\\frac{x^{3}}{3!}+o(x^{3}),\\qquad \\ln(1+x)=x-\\frac{x^{2}}{2}+\\frac{x^{3}}{3}+o(x^{3})'
    ],
    note: '**使用条件 / 常见误用**：只在 \\(x\\to 0\\)（麦克劳林）展开；展开到第几阶由「分子分母同阶」决定，多展开一项往往白算，少展开一项会漏项。',
    keywords: '泰勒 展开 佩亚诺 等价无穷小 麦克劳林 taylor',
    refs: [
      { label: '2021-num1-Q17', to: '/practice' },
      { label: '2018-num3-Q9', to: '/practice' }
    ],
    copyLatex: 'e^{x}=1+x+\\frac{x^{2}}{2!}+\\frac{x^{3}}{3!}+o(x^{3})'
  },
  {
    id: 'f-equiv',
    cat: 'limit',
    exams: ['数一', '数二', '数三'],
    title: '常用等价无穷小（\\(x\\to 0\\)）',
    path: '考研数学 / 高等数学 / 极限 / 等价替换',
    formulas: [
      '\\sin x\\sim\\tan x\\sim\\ln(1+x)\\sim e^{x}-1\\sim x,\\qquad 1-\\cos x\\sim\\frac{x^{2}}{2}',
      '(1+x)^{\\alpha}-1\\sim \\alpha x,\\qquad x-\\sin x\\sim \\frac{x^{3}}{6}'
    ],
    note: '**使用条件 / 常见误用**：只能对**整因子**替换；加减项中替换会把主部抵消（如 \\(\\tan x-\\sin x\\) 不能替换成 \\(x-x=0\\)）。',
    keywords: '等价无穷小 sin tan ln 1-cos 替换',
    refs: [{ label: '2024-num1-Q1', to: '/practice' }],
    copyLatex: '1-\\cos x\\sim \\frac{x^{2}}{2}'
  },
  {
    id: 'f-leibniz',
    cat: 'series',
    exams: ['数一', '数三'],
    title: '莱布尼茨判别法（交错级数）',
    path: '考研数学 / 高等数学 / 无穷级数 / 判敛',
    formulas: ['\\sum_{n=1}^{\\infty}(-1)^{n-1}u_n\\ \\text{收敛}\\iff u_n\\downarrow\\ \\text{且}\\ \\lim_{n\\to\\infty}u_n=0\\ (\\text{充分条件})'],
    note: '**使用条件 / 常见误用**：两条缺一不可；通项趋于 0 只是必要条件。判断「条件收敛」前必须先说明绝对值级数发散。',
    keywords: '莱布尼茨 交错级数 判别法 leibniz',
    refs: [
      { label: '2020-num1-Q11', to: '/practice' },
      { label: '2019-num1-Q4', to: '/practice' }
    ],
    copyLatex: '\\sum_{n=1}^{\\infty}(-1)^{n-1}u_n'
  },
  {
    id: 'f-p',
    cat: 'series',
    exams: ['数一', '数三'],
    title: '\\(p\\) 级数与比较判别法',
    path: '考研数学 / 高等数学 / 无穷级数 / 正项级数',
    formulas: ['\\sum_{n=1}^{\\infty}\\frac{1}{n^{p}}\\ \\text{收敛}\\iff p>1;\\qquad \\sum_{n=1}^{\\infty}\\frac{1}{n}\\ \\text{发散}'],
    note: '**使用条件 / 常见误用**：比较判别法的极限形式中，比较对象优先选 \\(p\\) 级数；别把 \\(\\frac{1}{\\sqrt n}\\)（\\(p=\\frac12\\)）误判为收敛。',
    keywords: 'p级数 调和 敛散性 比较判别法',
    refs: [{ label: '考点：级数判敛', to: '/kp' }],
    copyLatex: '\\sum_{n=1}^{\\infty}\\frac{1}{n^{p}}'
  },
  {
    id: 'f-green',
    cat: 'integral',
    exams: ['仅数一'],
    title: '格林公式',
    path: '考研数学 / 高等数学 / 曲线积分',
    formulas: ['\\oint_{\\partial D^{+}}P\\,\\mathrm{d}x+Q\\,\\mathrm{d}y=\\iint_{D}\\left(\\frac{\\partial Q}{\\partial x}-\\frac{\\partial P}{\\partial y}\\right)\\mathrm{d}x\\,\\mathrm{d}y'],
    note: '**使用条件 / 常见误用**：\\(P,Q\\) 在闭区域上有一阶连续偏导；曲线取正向（逆时针）；不封闭先补线，最后减掉补线积分。',
    keywords: '格林 曲线积分 补线 green',
    refs: [
      { label: '2024-num1-Q17', to: '/practice' },
      { label: '2021-num1-Q17', to: '/practice' }
    ],
    copyLatex: '\\oint_{\\partial D^{+}}P\\,dx+Q\\,dy=\\iint_{D}(\\frac{\\partial Q}{\\partial x}-\\frac{\\partial P}{\\partial y})\\,dx\\,dy'
  },
  {
    id: 'f-gauss',
    cat: 'integral',
    exams: ['仅数一'],
    title: '高斯公式',
    path: '考研数学 / 高等数学 / 曲面积分',
    formulas: ['\\oiint_{\\Sigma^{+}}P\\,\\mathrm{d}y\\mathrm{d}z+Q\\,\\mathrm{d}z\\mathrm{d}x+R\\,\\mathrm{d}x\\mathrm{d}y=\\iiint_{\\Omega}\\left(\\frac{\\partial P}{\\partial x}+\\frac{\\partial Q}{\\partial y}+\\frac{\\partial R}{\\partial z}\\right)\\mathrm{d}V'],
    note: '**使用条件 / 常见误用**：曲面封闭且取外侧；不封闭时补面（常用坐标面），注意补面的方向与符号。',
    keywords: '高斯 曲面积分 通量 gauss',
    refs: [{ label: '2023-num1-Q20', to: '/practice' }],
    copyLatex: '\\iiint_{\\Omega}(\\frac{\\partial P}{\\partial x}+\\frac{\\partial Q}{\\partial y}+\\frac{\\partial R}{\\partial z})\\,dV'
  },
  {
    id: 'f-newton',
    cat: 'integral',
    exams: ['数一', '数二', '数三'],
    title: '变上限积分与牛顿-莱布尼茨公式',
    path: '考研数学 / 高等数学 / 定积分',
    formulas: ['\\Phi(x)=\\int_{a}^{x}f(t)\\,\\mathrm{d}t\\Rightarrow \\Phi\'(x)=f(x),\\qquad \\int_{a}^{b}f(x)\\,\\mathrm{d}x=F(b)-F(a)'],
    note: '**使用条件 / 常见误用**：被积函数连续；上限为复合函数时别忘了链式法则 \\(\\frac{\\mathrm{d}}{\\mathrm{d}x}\\int_a^{g(x)}f(t)\\mathrm{d}t=f(g(x))g\'(x)\\)。',
    keywords: '牛顿 莱布尼茨 变上限 定积分',
    refs: [{ label: '2023-num1-Q3', to: '/practice' }],
    copyLatex: '\\frac{d}{dx}\\int_{a}^{g(x)}f(t)\\,dt=f(g(x))g\'(x)'
  },
  {
    id: 'f-parts',
    cat: 'integral',
    exams: ['数一', '数二', '数三'],
    title: '分部积分公式',
    path: '考研数学 / 高等数学 / 不定积分',
    formulas: ['\\int u\\,\\mathrm{d}v=uv-\\int v\\,\\mathrm{d}u'],
    note: '**使用条件 / 常见误用**：选 \\(u\\) 的顺序「反、对、幂、指、三」；循环出现的积分要移项，别无限循环。',
    keywords: '分部积分 反常积分 计算',
    refs: [{ label: '2023-num1-Q12', to: '/practice' }],
    copyLatex: '\\int u\\,dv=uv-\\int v\\,du'
  },
  {
    id: 'f-lagrange',
    cat: 'deriv',
    exams: ['数一', '数二', '数三'],
    title: '拉格朗日中值定理',
    path: '考研数学 / 高等数学 / 微分中值定理',
    formulas: ['f(b)-f(a)=f\'(\\xi)(b-a),\\qquad \\xi\\in(a,b)'],
    note: '**使用条件 / 常见误用**：闭区间连续、开区间可导；证明题出现 \\(f\'(\\xi)\\) 与 \\(b-a\\) 时优先考虑，双中值问题要拆区间分别用。',
    keywords: '拉格朗日 中值定理 罗尔 证明',
    refs: [{ label: '考点：中值定理与证明', to: '/kp' }],
    copyLatex: 'f(b)-f(a)=f\'(\\xi)(b-a)'
  },
  {
    id: 'f-eigen',
    cat: 'matrix',
    exams: ['数一', '数二', '数三'],
    title: '特征值的和与积',
    path: '考研数学 / 线性代数 / 特征值与特征向量',
    formulas: ['\\sum_{i=1}^{n}\\lambda_i=\\operatorname{tr}(A),\\qquad \\prod_{i=1}^{n}\\lambda_i=|A|'],
    note: '**使用条件 / 常见误用**：可用于快速验算第三个特征值；\\(A\\) 可对角化需 \\(k\\) 重特征值对应 \\(k\\) 个线性无关特征向量。',
    keywords: '特征值 迹 行列式 相似 对角化',
    refs: [{ label: '2024-num1-Q21', to: '/practice' }],
    copyLatex: '\\sum_{i=1}^{n}\\lambda_i=\\operatorname{tr}(A)'
  },
  {
    id: 'f-normal',
    cat: 'prob',
    exams: ['数一', '数三'],
    title: '常见分布的数字特征',
    path: '考研数学 / 概率论与数理统计 / 随机变量',
    formulas: [
      'X\\sim N(\\mu,\\sigma^{2}):\\ E(X)=\\mu,\\ D(X)=\\sigma^{2}',
      'X\\sim B(n,p):\\ E(X)=np,\\ D(X)=np(1-p);\\qquad X\\sim P(\\lambda):\\ E=D=\\lambda'
    ],
    note: '**使用条件 / 常见误用**：正态标准化 \\(Z=\\frac{X-\\mu}{\\sigma}\\) 后查表；指数分布 \\(X\\sim E(\\lambda)\\) 时 \\(E(X)=\\frac1\\lambda\\)，别记反。',
    keywords: '正态 二项 泊松 指数 期望 方差 数字特征',
    refs: [{ label: '2024-num1-Q22', to: '/practice' }],
    copyLatex: 'X\\sim N(\\mu,\\sigma^{2}): E(X)=\\mu, D(X)=\\sigma^{2}'
  },
  {
    id: 'f-clt',
    cat: 'prob',
    exams: ['数一', '数三'],
    title: '中心极限定理（列维-林德伯格）',
    path: '考研数学 / 概率论与数理统计 / 极限定理',
    formulas: ['\\frac{1}{\\sigma\\sqrt n}\\sum_{i=1}^{n}(X_i-\\mu)\\xrightarrow{d}N(0,1)'],
    note: '**使用条件 / 常见误用**：独立同分布、方差有限；和大数定律混用——大数定律说「稳定到均值」，中心极限定理说「波动近似正态」。',
    keywords: '中心极限定理 大数定律 切比雪夫 依概率收敛',
    refs: [{ label: '考点：大数定律与中心极限定理', to: '/kp' }],
    copyLatex: '\\frac{1}{\\sigma\\sqrt n}\\sum_{i=1}^{n}(X_i-\\mu)\\xrightarrow{d}N(0,1)'
  }
]
