plugins {
    id("build-logic.jvm-library")
}
base.archivesName = "jmeter-plugins-gitee-assertions"
dependencies {
    api(projects.src.core)
    api(projects.src.components)
    implementation("com.jayway.jsonpath:json-path")
    implementation("org.json:json")
    implementation("org.skyscreamer:jsonassert") {
        // jsonassert 的传递依赖 android-json(2013年,仅8个类)与上方声明的 org.json:json(发行版中的 json-20231013.jar)
        // 同为 org.json 包，部署到 lib/ 后按文件名排序 android-json 靠前，会遮蔽新版 API(keySet/getBigDecimal/toMap 等)。
        // 排除后 jsonassert 使用上方显式声明的 org.json:json(jsonassert 自身只带一个 JSONString 接口，不带实现)，
        // 实测 JSONAssert 断言正常。
        exclude(group = "com.vaadin.external.google", module = "android-json")
    }
}
