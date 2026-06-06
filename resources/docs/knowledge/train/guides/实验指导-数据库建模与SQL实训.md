# 实验指导：数据库建模与 SQL 实训

## 一、实验目标

本实验围绕课程实训管理场景设计数据库表结构，并使用 SQL 完成数据插入、查询、统计和异常排查。实验强调业务建模能力和 SQL 结果解释能力。

完成实验后，学生应能够：

1. 根据课程、学生、实验任务、提交记录等业务对象设计表。
2. 理解主键、外键、唯一约束和普通索引的作用。
3. 编写常用查询 SQL。
4. 根据错误提示修正字段名、表名、约束冲突和类型不匹配问题。
5. 提交结构化 SQL 文件和实验报告。

## 二、业务背景

数字化高校实训平台需要记录学生参与课程实训的过程。一个课程可以包含多个实验任务，一个学生可以加入多个课程，一个实验任务可以有多次提交记录。

本实验不要求修改真实平台数据库，只在课程提供的个人实验库中完成。

## 三、建议数据模型

### 课程表 course

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | bigint | 课程 ID |
| course_code | varchar | 课程编码 |
| course_name | varchar | 课程名称 |
| teacher_name | varchar | 授课教师 |
| term_name | varchar | 学期 |

### 学生表 student

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | bigint | 学生 ID |
| student_no | varchar | 学号 |
| student_name | varchar | 姓名 |
| class_name | varchar | 班级 |

### 实验任务表 lab_task

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | bigint | 任务 ID |
| course_id | bigint | 课程 ID |
| task_name | varchar | 实验名称 |
| due_time | datetime | 截止时间 |
| score_weight | decimal | 分值权重 |

### 提交记录表 lab_submission

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | bigint | 提交 ID |
| task_id | bigint | 实验任务 ID |
| student_id | bigint | 学生 ID |
| submit_time | datetime | 提交时间 |
| status | varchar | 提交状态 |
| score | decimal | 得分 |

## 四、实验任务

### 任务 1：建表

根据上面的数据模型创建表。要求：

- 每张表必须有主键。
- `course_code`、`student_no` 建议设置唯一约束。
- `lab_task.course_id`、`lab_submission.task_id`、`lab_submission.student_id` 应体现关联关系。
- 字段命名使用小写字母和下划线。

### 任务 2：插入测试数据

至少插入：

- 2 门课程。
- 5 名学生。
- 4 个实验任务。
- 10 条提交记录。

测试数据应贴近实训平台场景，例如“Linux 服务部署实验”“数据库 SQL 实训”“云端环境使用实验”。

### 任务 3：完成查询

编写 SQL 回答以下问题：

1. 查询某门课程下的全部实验任务。
2. 查询某个学生的全部提交记录。
3. 统计每个实验任务的已提交人数。
4. 查询逾期提交记录。
5. 查询每名学生的平均得分。

### 任务 4：解释查询结果

实验报告中不仅要贴 SQL，还要说明查询结果代表什么。例如“已提交人数低于班级人数，说明仍有学生未完成该任务”。

## 五、常见错误处理

### Unknown column

字段名写错或表别名写错。应先执行：

```sql
DESC 表名;
```

确认真实字段名。

### Duplicate entry

违反唯一约束。例如同一个学号重复插入。应检查测试数据是否重复。

### Cannot add or update a child row

外键引用的数据不存在。例如提交记录引用了不存在的学生 ID。应先插入父表数据，再插入子表数据。

### Incorrect datetime value

时间格式错误。建议统一使用：

```text
YYYY-MM-DD HH:mm:ss
```

## 六、提交要求

提交内容包括：

1. 建表 SQL。
2. 插入测试数据 SQL。
3. 五个查询问题的 SQL 和结果截图。
4. 错误排查记录。
5. 对数据模型的简要说明。

## 七、评分重点

- 表结构是否能表达课程实训业务关系。
- SQL 是否能正确运行。
- 查询结果是否有解释。
- 是否能说明错误原因和修复过程。

