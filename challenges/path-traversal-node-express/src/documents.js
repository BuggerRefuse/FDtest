'use strict';

// DocHub 公开资料清单。
// 文件实体位于 /app/docs，只通过 GET /download?file=<filename> 读取；
// 该清单即业务上允许展示与下载的全部资料。
const DOCUMENTS = [
  {
    filename: 'product-manual.md',
    title: 'DocHub 产品手册 v2.4',
    summary: '了解文档空间、版本管理与团队协作的完整功能，包含快速上手步骤与常见问题。',
    category: '产品手册',
    categoryKey: 'manual',
    icon: 'book',
    version: 'v2.4',
    updatedAt: '2026-12-18',
  },
  {
    filename: 'training-guide.txt',
    title: '新成员培训资料',
    summary: '面向新加入成员的入门学习路径：账号开通、资料检索、下载规范与协作约定。',
    category: '培训资料',
    categoryKey: 'training',
    icon: 'training',
    version: '2026.12',
    updatedAt: '2026-11-30',
  },
  {
    filename: 'quarterly-report.txt',
    title: '2026 年第四季度产品报告',
    summary: '第四季度文档使用情况、版本发布节奏与下一季度产品规划摘要。',
    category: '季度报告',
    categoryKey: 'report',
    icon: 'report',
    version: 'Q4 2026',
    updatedAt: '2026-12-22',
  },
];

module.exports = { DOCUMENTS };
