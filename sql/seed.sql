-- 考点图谱初始化种子数据（契约来源：docs/01-系统设计文档.md §4.3.2）
-- 说明：仅铺「科目 → 章 → 考点 → 原子知识点」骨架，便于题源 kpPaths 挂载与验证；
--      exam_frequency 为「历年平均分值/考频」统计量，difficulty_avg 为占位标注，导入真实题库后按实测回填。
USE kymath;

SET FOREIGN_KEY_CHECKS = 0;
TRUNCATE TABLE kp_closure;
TRUNCATE TABLE knowledge_point;
SET FOREIGN_KEY_CHECKS = 1;

INSERT INTO knowledge_point (id, subject, parent_id, path, level, name, applicable_exams, exam_frequency, difficulty_avg, summary, sort_no) VALUES
(1,    'MATH', NULL, 'math', 1, '考研数学', 7, NULL, NULL, '数学一 / 数学二 / 数学三', 0),

(11,   'MATH', 1, 'math/calculus', 2, '高等数学', 7, 82.00, 0.62, '微积分主体，三科占比最高', 1),
(12,   'MATH', 1, 'math/linear_algebra', 2, '线性代数', 7, 34.00, 0.55, '行列式、矩阵、向量组、方程组、特征值、二次型', 2),
(13,   'MATH', 1, 'math/probability', 2, '概率论与数理统计', 5, 34.00, 0.58, '数二不考概率统计，applicable_exams=5', 3),

(111,  'MATH', 11, 'math/calculus/limit', 3, '函数、极限、连续', 7, 22.00, 0.60, '内容包括：极限计算、连续性判定、无穷小比较', 1),
(112,  'MATH', 11, 'math/calculus/differential', 3, '一元函数微分学', 7, 26.00, 0.63, '内容包括：导数与微分、中值定理、单调性与极值', 2),
(113,  'MATH', 11, 'math/calculus/integral', 3, '一元函数积分学', 7, 24.00, 0.64, '内容包括：不定积分、定积分、反常积分与应用', 3),
(114,  'MATH', 11, 'math/calculus/multivariable', 3, '多元函数微积分学', 7, 30.00, 0.66, '内容包括：偏导数、全微分、重积分', 4),
(115,  'MATH', 11, 'math/calculus/series', 3, '无穷级数', 5, 16.00, 0.68, '数一、数三考；内容包括判敛、幂级数展开与求和', 5),
(116,  'MATH', 11, 'math/calculus/ode', 3, '常微分方程', 7, 12.00, 0.60, '内容包括：一阶方程、可降阶方程、二阶线性方程', 6),
(117,  'MATH', 11, 'math/calculus/vector_geometry', 3, '向量代数与空间解析几何', 1, 10.00, 0.55, '仅数学一', 7),
(118,  'MATH', 11, 'math/calculus/line_surface_integral', 3, '曲线曲面积分', 1, 18.00, 0.74, '仅数学一，数一难点', 8),

(1111, 'MATH', 111, 'math/calculus/limit/equiv_infinitesimal', 4, '等价无穷小', 7, 16.00, 0.58, '乘除可替换，加减需谨慎', 1),
(1112, 'MATH', 111, 'math/calculus/limit/lhopital', 4, '洛必达法则', 7, 10.00, 0.55, '0/0 与 ∞/∞ 型，注意可导与极限存在前提', 2),
(1113, 'MATH', 111, 'math/calculus/limit/squeeze', 4, '夹逼定理', 7, 6.00, 0.66, '放缩与两端极限一致', 3),
(1121, 'MATH', 112, 'math/calculus/differential/derivative_def', 4, '导数定义', 7, 8.00, 0.60, '定义式与增量比', 1),
(1122, 'MATH', 112, 'math/calculus/differential/taylor', 4, '泰勒公式', 5, 12.00, 0.72, '带佩亚诺/拉格朗日余项展开', 2),
(1131, 'MATH', 113, 'math/calculus/integral/by_parts', 4, '分部积分', 7, 9.00, 0.58, '选 u 与 dv 的次序', 1),
(1132, 'MATH', 113, 'math/calculus/integral/application', 4, '定积分应用', 7, 10.00, 0.62, '面积、体积、弧长、物理应用', 2),
(1141, 'MATH', 114, 'math/calculus/multivariable/partial', 4, '偏导数与全微分', 7, 9.00, 0.60, '链式法则与隐函数求导', 1),
(1142, 'MATH', 114, 'math/calculus/multivariable/double_integral', 4, '二重积分', 7, 12.00, 0.66, '换序、极坐标、对称性', 2),
(1161, 'MATH', 116, 'math/calculus/ode/first_order_linear', 4, '一阶线性微分方程', 7, 6.00, 0.58, '标准形与积分因子', 1),

(121,  'MATH', 12, 'math/linear_algebra/determinant', 3, '行列式', 7, 8.00, 0.52, '性质与展开、范德蒙德行列式', 1),
(122,  'MATH', 12, 'math/linear_algebra/matrix', 3, '矩阵', 7, 10.00, 0.55, '运算、逆、秩', 2),
(123,  'MATH', 12, 'math/linear_algebra/vector_group', 3, '向量组', 7, 8.00, 0.56, '线性相关与极大无关组', 3),
(124,  'MATH', 12, 'math/linear_algebra/linear_system', 3, '线性方程组', 7, 12.00, 0.58, '解的判定与基础解系', 4),
(125,  'MATH', 12, 'math/linear_algebra/eigen', 3, '特征值与特征向量', 7, 12.00, 0.62, '相似对角化', 5),
(126,  'MATH', 12, 'math/linear_algebra/quadratic_form', 3, '二次型', 7, 8.00, 0.64, '标准形、正定性', 6),

(131,  'MATH', 13, 'math/probability/event', 3, '随机事件与概率', 5, 6.00, 0.52, '古典概型、条件概率、独立性', 1),
(132,  'MATH', 13, 'math/probability/random_variable', 3, '一维随机变量', 5, 8.00, 0.56, '分布函数、密度、常见分布', 2),
(133,  'MATH', 13, 'math/probability/multi_random_variable', 3, '多维随机变量', 5, 10.00, 0.64, '联合分布、边缘、独立性', 3),
(134,  'MATH', 13, 'math/probability/numeric_characteristic', 3, '随机变量数字特征', 5, 8.00, 0.58, '期望、方差、协方差', 4),
(135,  'MATH', 13, 'math/probability/lln_clt', 3, '大数定律与中心极限定理', 5, 6.00, 0.62, '切比雪夫、CLT 近似', 5),
(136,  'MATH', 13, 'math/probability/statistics', 3, '数理统计', 5, 8.00, 0.66, '抽样分布、参数估计、假设检验', 6);

-- kp_closure 闭包表：递归展开自身与全部后代
INSERT INTO kp_closure (ancestor, descendant, depth)
WITH RECURSIVE c AS (
  SELECT id AS ancestor, id AS descendant, 0 AS depth FROM knowledge_point
  UNION ALL
  SELECT c.ancestor, kp.id, c.depth + 1
  FROM c JOIN knowledge_point kp ON kp.parent_id = c.descendant
)
SELECT ancestor, descendant, depth FROM c;
