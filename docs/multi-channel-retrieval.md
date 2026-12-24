# 课程知识库的多通道检索

当问题需要检索知识库时，`MultiChannelRetrievalEngine` 根据子问题的意图分数选择检索通道。两个通道都满足条件时并行执行。

## 通道选择

| 通道 | 默认触发条件 | 检索范围 |
| --- | --- | --- |
| 意图定向检索 | 至少一个知识库意图得分不低于 0.4 | 命中意图对应的集合 |
| 向量全局检索 | 无意图、最高分低于 0.6、仅有一个意图且得分低于 0.8，或定向通道关闭 | 未删除知识库中配置的所有非空集合 |

表中各条件以相应通道已启用为前提。全局检索不按课程或班级隔离资料。

例如，问题「如何查看容器启动日志？」只命中一个 Docker 实验意图，得分为 0.72。该分数达到定向检索下限，又低于单意图补充阈值，因此两个通道都会执行。如果同一意图得分为 0.85，则只执行定向检索。

## 配置与结果处理

在 [application.yaml](../bootstrap/src/main/resources/application.yaml) 的 `rag.search.channels` 下配置通道。未显式设置的属性使用 [SearchChannelProperties](../bootstrap/src/main/java/com/nageoffer/ai/ragent/rag/config/SearchChannelProperties.java) 中的默认值。

| 配置项 | 当前值 | 用途 |
| --- | --- | --- |
| `intent-directed.min-intent-score` | 0.4 | 过滤低分知识库意图 |
| `vector-global.confidence-threshold` | 0.6 | 最高意图分低于该值时补充全局检索 |
| `vector-global.single-intent-supplement-threshold` | 0.8 | 只有一个意图时使用的补充检索阈值 |
| `intent-directed.top-k-multiplier` | 2 | 定向检索的候选数量倍数 |
| `vector-global.top-k-multiplier` | 3 | 全局检索的候选数量倍数 |

[检索引擎](../bootstrap/src/main/java/com/nageoffer/ai/ragent/rag/core/retrieve/MultiChannelRetrievalEngine.java) 合并结果后按顺序调用后处理器。去重时优先使用分块 ID，缺少 ID 时使用文本哈希。启用重排序后，系统根据问题与候选片段的相关性重新排序。

## 排查检索结果

- 没有匹配的片段时，先检查文档是否完成分块和向量化，再确认意图绑定的集合名称。
- 其他课程的资料混入时，查看是否触发了全局检索，并检查各课程文档中的实验名称是否明确。
- 正确片段已召回但未进入最终上下文时，对比重排序前后的结果和返回数量。
