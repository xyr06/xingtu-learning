package com.a3.multi_agent_backend.agent.planning;

import java.util.List;
import java.util.Map;

final class CourseStudyGuides {
    private static final Map<String, Guide> GUIDES = Map.of(
            "TCP连接管理", new Guide(
                    List.of("客户端请求建立连接", "服务端确认并回送初始序号", "客户端确认，双方可以传输数据"),
                    "一条模拟 TCP 建连记录缺少最后一个确认。判断连接建立流程是否完整。",
                    "记录卡片 A 为客户端请求，B 为服务端确认并请求，C 为客户端确认。先用 A、B，再加入 C。",
                    List.of("按发送方向排好 A、B、C。", "分别解释两端何时获知对方的序号和收发状态。",
                            "比较 A、B 与 A、B、C，标出缺失的确认。"),
                    "提交三步消息顺序和双方的确认关系，指出缺少 C 时不能把该记录判断为完整握手。"),
            "DNS域名解析", new Guide(
                    List.of("应用交给递归解析器查询域名", "解析器检查缓存或向其他服务器查询", "返回资源记录，应用获得所需结果"),
                    "对比一条命中缓存的域名查询与一条没有命中缓存的查询，解释两者路径差异。",
                    "合成记录 A 为解析器已有缓存，记录 B 为缓存为空且权威服务器能提供地址记录。",
                    List.of("给两条查询分别画出客户端和解析器之间的消息。", "标出何时可直接使用缓存，何时需要查询其他服务器。",
                            "指出返回的是 DNS 资源记录，再与后续 HTTP 请求区分。"),
                    "提交两条流程，明确递归请求与解析器的后续查找，并解释缓存对查询路径的影响。"),
            "二分查找", new Guide(
                    List.of("确认序列非降序，将两端下标设为待查区间", "比较中点与目标，按大小排除半个区间",
                            "命中则返回下标，区间为空则报告未找到"),
                    "用二分查找分别查找存在和不存在的目标，检查区间是否会正确收缩。",
                    "使用非降序数组 [2, 5, 8, 12, 16]，下标从 0 开始。分别查找目标 12 和 7。",
                    List.of("用闭区间记录每一步的左右边界、中点和中点值。",
                            "中点值小于目标时把左边界移到中点右侧，大于目标时把右边界移到中点左侧。",
                            "分别以命中下标或区间为空结束，解释为什么乱序序列不能直接按这个规则排除一半。"),
                    "目标 12 返回下标 3，目标 7 报告未找到。逐步记录的区间必须收缩，且保留仍可能包含目标的下标。"));

    private CourseStudyGuides() {}

    static boolean hasFlow(String topic) { return GUIDES.containsKey(topic); }

    static Guide forTopic(String topic) { return GUIDES.get(topic); }

    record Guide(List<String> flow, String task, String input, List<String> steps, String criterion) {}
}
