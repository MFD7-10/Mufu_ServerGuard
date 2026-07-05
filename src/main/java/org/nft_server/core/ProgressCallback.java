package org.nft_server.core;

/**
 * 扫描进度回调。CLI 与 GUI 通用,让核心逻辑不依赖具体输出方式。
 * 默认空实现,调用方按需覆盖。
 */
public interface ProgressCallback {

    /** 空回调(不关心进度时使用)。 */
    ProgressCallback NONE = new ProgressCallback() {
    };

    /** 开始处理某个目标(如某个 JAR)。 */
    default void onStart(String target, int index, int total) {
    }

    /** 某个目标处理完成。 */
    default void onDone(String target, int index, int total) {
    }

    /** 处理某个目标出错(不中断整体)。 */
    default void onError(String target, Exception e) {
    }
}
