# PortfolioManager Android R8 保留规则：精简、只保护序列化/入口/元数据边界。

# Kotlin 元数据与注解，供 Kotlin 运行时和 Compose 编译器生成代码使用。
-keepattributes *Annotation*,InnerClasses,EnclosingMethod,Signature,Exceptions
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**

# 枚举通过 values()/valueOf 反射式枚举/名称映射，保留安全。
-keepclassmembers,allowoptimization enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# 协程：保留 CoroutineContext/Continuation 相关的 volatile 字段。
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.**

# 应用入口与自定义状态入口（Manifest 入口之外显式保留，避免 R8 误裁）。
-keep class io.portfoliomanager.android.MainActivity { <init>(); }
-keep class io.portfoliomanager.android.ui.MainViewModel { <init>(...); }

# 领域/账本模型字段供 Compose 状态与手动 JSON 编解码读取，保留字段名与数据类成员。
-keep class io.portfoliomanager.android.domain.** { *; }

# ViewModel 的私有/内部构造与实现细节不额外保留；不启用全局反射保留以免膨胀。