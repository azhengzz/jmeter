package com.gitee.qa.jmeter.protocol.httpud.sampler;
import com.gitee.qa.jmeter.protocol.httpud.util.HTTPUDArgument;

import com.gitee.qa.jmeter.protocol.httpud.config.HTTPUDConfigElement;
import com.gitee.qa.jmeter.protocol.httpud.util.gui.HTTPUDArgumentsGui;
import org.apache.commons.lang3.StringUtils;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.protocol.http.control.Header;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.sampler.HTTPSampleResult;
import org.apache.jmeter.protocol.http.sampler.HTTPSampler;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.sampler.HTTPAbstractImpl;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerFactory;
import org.apache.jmeter.protocol.http.util.HTTPArgument;
import org.apache.jmeter.protocol.http.util.HTTPConstants;
import org.apache.jmeter.protocol.http.util.HTTPFileArg;
import org.apache.jmeter.protocol.http.util.HTTPFileArgs;
import org.apache.jmeter.samplers.Entry;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class HTTPUDSampler extends HTTPSamplerBase {

    private static final Logger LOG = LoggerFactory.getLogger(HTTPUDSampler.class);

    public static final String VARIABLE_NAME = "HTTPUDSampler.variable_name"; // $NON-NLS-1$

    // 当前sampler关联的HTTP User Defined Element Configuration 组件对象
    HTTPUDConfigElement config;

    private transient HTTPAbstractImpl impl;

    // 仅在 sample(URL, ...) 执行期间 > 0；避免配置合并阶段(TestCompiler -> setHeaderManager)
    // 把配置元件的请求头回写进 sampler 属性。用深度计数而非布尔值，兼容重定向/嵌入资源
    // 下载时 sample(URL, ...) 的嵌套调用：内层返回后外层仍需合并请求头。
    private transient int samplingDepth;

    public static final String RegexMatch = "@\\{(\\w+)}";  // 参数声明匹配的正则规则

    /** Pattern 是线程安全的，避免在采样热路径上为每个请求/每个头重复编译。 */
    private static final Pattern PARAMETER_PATTERN = Pattern.compile(RegexMatch);

    /** 一次外层 sample(URL,...) 只构建一次 merged HeaderManager，避免每次 getHeaderManager() 深拷贝。 */
    private transient HeaderManager mergedHeaderManager;

    // HTTP User Defined Element Configuration配置元件中的自定义参数，{参数名:参数默认值}
    Map<String, String> parametersValueMap;
    // HTTP User Defined Element Configuration配置元件中的自定义参数，{参数名:必传项}
    Map<String, Boolean> parametersRequiredMap;
    // HTTP User Defined Sampler中的传参，{参数名:参数值}
    Map<String, String> argumentsValueMap;
    // HTTP ser Defined Configuration配置元件中请求头参数，{参数:值}
    Map<String, String> httpHeaderArgumentsValueMap;

    /**
     * {@inheritDoc}
     */
    @Override
    public void testStarted() {
        super.testStarted();
    }

    @Override
    public void testEnded() {
        super.testEnded();
    }

    @Override
    public SampleResult sample(Entry e) {
        mergedHeaderManager = null; // 每次迭代重新解析配置与请求头
        try {
            config = HTTPUDConfigElement.getHTTPUDConfigElement(getVariableName().trim());
            parametersValueMap = config.getUserDefinedParametersValueAsMap();
            parametersRequiredMap = config.getUserDefinedParametersRequiredAsMap();
            argumentsValueMap = getHTTPUDSamplerArgumentsValueAsMap();
            httpHeaderArgumentsValueMap = config.getHTTPHeaderArgumentsValueAsMap();
            // 当 HTTP User Defined Element Configuration 中自定义参数设置了必传参数，但HTTPUDSampler没有传惨的话需要报错返回
            StringBuilder requiredParameterNotPassError = new StringBuilder();
            for (String parameterName : parametersRequiredMap.keySet()){
                // 如果自定义参数中该参数设置必传，并且Sampler传参中没有传递该参数，则抛出异常
                if (parametersRequiredMap.get(parameterName) && !argumentsValueMap.containsKey(parameterName) ){
                    requiredParameterNotPassError.append(String.format("检测到HTTP User Defined Element Configuration中配置参数: %s 为必传参数，但当前请求传参中未包含该参数。\n", parameterName));
                }
            }
            if (StringUtils.isNotBlank(requiredParameterNotPassError.toString())){
                throw new RuntimeException(requiredParameterNotPassError.toString());
            }
        } catch (RuntimeException exception){
            HTTPSampleResult httpSampleResult = new HTTPSampleResult();
            httpSampleResult.setSampleLabel(getName());
            httpSampleResult.sampleStart();
            return errorResult(exception, httpSampleResult);
        }
        return super.sample(e);
    }

    @Override
    protected HTTPSampleResult sample(URL u, String method, boolean areFollowingRedirect, int depth) {
        // When Retrieve Embedded resources + Concurrent Pool is used
        // as the instance of Proxy is cloned, we end up with impl being null
        // testIterationStart will not be executed but it's not a problem for 51380 as it's download of resources
        // so SSL context is to be reused
        if (impl == null) { // Not called from multiple threads, so this is OK
            try {
                impl = HTTPSamplerFactory.getImplementation(getImplementation(), this);
            } catch (Exception ex) {
                return errorResult(ex, new HTTPSampleResult());
            }
        }
        // 5.1.1 中 HTTPAbstractImpl.sample() 是 public，扩展可直接调用；5.6.3 改为 protected，
        // 而本类不在 org.apache.jmeter.protocol.http.sampler 包内，只能通过反射调用。
        // 配置元件请求头的注入改由下方 getHeaderManager() 完成，不再需要向 core 移植
        // sampleWithHTTPArguments；若将来要消除反射，需在 core 中放开该方法。
        boolean outermost = samplingDepth == 0;
        samplingDepth++;
        try {
            java.lang.reflect.Method sampleMethod = HTTPAbstractImpl.class
                    .getDeclaredMethod("sample", URL.class, String.class, boolean.class, int.class);
            sampleMethod.setAccessible(true);
            return (HTTPSampleResult) sampleMethod.invoke(impl, u, method, areFollowingRedirect, depth);
        } catch (Exception ex) {
            return errorResult(ex, new HTTPSampleResult());
        } finally {
            samplingDepth--;
            if (outermost) {
                mergedHeaderManager = null; // 外层采样结束即失效，避免跨迭代/跨请求复用
            }
        }
    }

    /**
     * 采样阶段把 HTTPUDConfigElement 请求头 tab 的参数合并进 HeaderManager，
     * 同名头以配置元件为准。请求头值不做 @{p_name} 替换（与 5.1.1 一致，
     * 见 HTTPHeaderParametersGui 的提示）。非采样阶段返回标准 HeaderManager，
     * 避免 TestCompiler 配置合并时把请求头固化进 sampler。
     *
     * <p>ASyncSample 通过 {@code AbstractTestElement.clone()} 生成子 sampler，
     * 普通 Java 字段不会被复制，因此这里在需要时按 VARIABLE_NAME 属性重新解析
     * 配置元件（{@link #ensureHeaderContext()}），使并行嵌入资源请求同样带上配置头。
     *
     * <p>一次外层 sample(URL,...) 内只读构建一次 merged 结果并缓存，避免
     * HeaderManager.clone() 的反射深拷贝与正则编译进入每请求热路径。
     */
    @Override
    public HeaderManager getHeaderManager() {
        if (samplingDepth == 0) {
            return super.getHeaderManager();
        }
        if (mergedHeaderManager == null) {
            if (httpHeaderArgumentsValueMap == null) {
                // 仅克隆体（ASyncSample）需要重新解析；正常采样路径由 sample(Entry) 初始化
                try {
                    ensureHeaderContext();
                } catch (RuntimeException ex) {
                    LOG.warn("Cannot resolve HTTPUD configuration for header merge, using standard headers", ex);
                    // 清空半初始化的上下文，避免后续 config 访问器拿到残缺字段；
                    // 空 map 同时阻止同一采样内重复重试与重复告警。
                    config = null;
                    parametersValueMap = null;
                    parametersRequiredMap = null;
                    argumentsValueMap = null;
                    httpHeaderArgumentsValueMap = java.util.Collections.emptyMap();
                    return super.getHeaderManager();
                }
            }
            if (httpHeaderArgumentsValueMap == null || httpHeaderArgumentsValueMap.isEmpty()) {
                return super.getHeaderManager();
            }
            HeaderManager standard = super.getHeaderManager();
            HeaderManager merged = standard == null ? new HeaderManager() : (HeaderManager) standard.clone();
            // HTTP 头名大小写不敏感：按小写名去重（后出现的覆盖前面的），
            // 但发出的头名仍保留用户录入的原始大小写。
            Map<String, Map.Entry<String, String>> normalized = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : httpHeaderArgumentsValueMap.entrySet()) {
                String name = entry.getKey();
                if (StringUtils.isBlank(name)) {
                    continue;
                }
                normalized.put(name.trim().toLowerCase(Locale.ROOT), entry);
            }
            for (Map.Entry<String, String> entry : normalized.values()) {
                String name = entry.getKey().trim();
                merged.removeHeaderNamed(name);
                // 与 5.1.1 一致：请求头 tab 的属性值不支持 @{p_name} 声明，原样发送。
                merged.add(new Header(name, entry.getValue()));
            }
            mergedHeaderManager = merged;
        }
        return mergedHeaderManager;
    }

    /**
     * 克隆体（ASyncSample 并行嵌入资源）没有普通字段，按 JMeter 属性重新解析
     * 配置元件与参数表。与 sample(Entry) 的解析结果保持一致。
     */
    private void ensureHeaderContext() {
        if (config == null) {
            config = HTTPUDConfigElement.getHTTPUDConfigElement(getVariableName().trim());
        }
        if (parametersValueMap == null) {
            parametersValueMap = config.getUserDefinedParametersValueAsMap();
        }
        if (parametersRequiredMap == null) {
            parametersRequiredMap = config.getUserDefinedParametersRequiredAsMap();
        }
        if (argumentsValueMap == null) {
            argumentsValueMap = getHTTPUDSamplerArgumentsValueAsMap();
        }
        if (httpHeaderArgumentsValueMap == null) {
            httpHeaderArgumentsValueMap = config.getHTTPHeaderArgumentsValueAsMap();
        }
    }

    // 判断属性值是否存在参数 形如：@{p_name}
    // TODO 思考必传参数是否还有必要填写默认值吗？目前的想法是没有必要
    public String replacePropertyValueWithArgument(String propertyValue) throws RuntimeException {
        Matcher rm = PARAMETER_PATTERN.matcher(propertyValue);
        while(rm.find()){
            String parameterName = rm.group(1);
            if (parametersValueMap.containsKey(parameterName)){  // 表示该参数已在HTTPUDConfigElement中自定义参数定义过
                // 判断该参数是否是必传
                if (parametersRequiredMap.get(parameterName)){  // 表示该参数必传
                    if (!argumentsValueMap.containsKey(parameterName)){  // 如果必传参数HTTPUDSampler没有传递，则抛出异常
                        throw new RuntimeException(String.format("参数: %s 在HTTP User Defined Element Configuration已定义为必传参数，但当前HTTP User Defined Sampler没有传该参数！", parameterName));
                    }else {  // 如果必传参数HTTPUDSampler有传递，则使用传递的参数值
                        String argumentsValue = argumentsValueMap.get(parameterName);
                        propertyValue = propertyValue.replace(String.format("@{%s}", parameterName), argumentsValue);
                    }
                }else {  // 表示该参数非必传
                    if (!argumentsValueMap.containsKey(parameterName)){  // 如果非必传参数HTTPUDSampler没有传递，则使用默认值
                        String parametersValue = parametersValueMap.get(parameterName);
                        propertyValue = propertyValue.replace(String.format("@{%s}", parameterName), parametersValue);
                    }else {  // 如果非必传参数HTTPUDSampler有传递，则使用传递的参数值
                        String argumentsValue = argumentsValueMap.get(parameterName);
                        propertyValue = propertyValue.replace(String.format("@{%s}", parameterName), argumentsValue);
                    }
                }
            }else {  // 对于参数没有在HTTPUDConfigElement中定义过，则不对原属性值进行处理
                // do nothing
            }
        }
        return propertyValue;
    }

    // 判断属性值中是否存在声明参数
    private boolean existParameter(String propertyValue){
        return PARAMETER_PATTERN.matcher(propertyValue).find();
    }

    public String getVariableName() {
        return getPropertyAsString(VARIABLE_NAME);
    }

    // 获取HTTPUDSampler传递的参数
    public Arguments getHTTPUDSamplerArguments() {
        Arguments args = (Arguments) getProperty(HTTPUDArgumentsGui.HTTP_USER_DEFINED_ARGUMENTS).getObjectValue();
        return args;
    }

    // 获取HTTPUDSampler传递的参数
    public Map<String, String> getHTTPUDSamplerArgumentsValueAsMap() {
        PropertyIterator iter = getHTTPUDSamplerArguments().iterator();
        Map<String, String> argMap = new LinkedHashMap<>();
        while (iter.hasNext()) {
            Argument arg = (Argument) iter.next().getObjectValue();
            // Because CollectionProperty.mergeIn will not prevent adding two
            // properties of the same name, we need to select the first value so
            // that this element's values prevail over defaults provided by
            // configuration
            // elements:
            if (!argMap.containsKey(arg.getName())) {
                argMap.put(arg.getName(), arg.getValue());
            }
        }
        return argMap;
    }

    @Override
    public String toString() {
        try {
            StringBuilder stringBuffer = new StringBuilder();
            stringBuffer.append(this.getUrl().toString());
            // Append body if it is a post or put
            String method = getMethod();
            if (HTTPConstants.POST.equals(method) || HTTPConstants.PUT.equals(method)) {
                stringBuffer.append("\nQuery Data: ");
                stringBuffer.append(getQueryString());
            }
            return stringBuffer.toString();
        } catch (MalformedURLException | NullPointerException e) {
            return "";
        }
    }

    // 协议
    public String getProtocol(){
        String protocol;
        protocol = config.getProtocol();
        // 如果从config（HTTP User Defined Element Configuration）组件中获取不到，则会从”HTTP请求默认值“组件中获取
        if (StringUtils.isBlank(protocol)){
            protocol = super.getProtocol();
        }
        return replacePropertyValueWithArgument(protocol);
    }

    // 服务器名称或IP
    public String getDomain(){
        String domain;
        domain = config.getDomain();
        if (StringUtils.isBlank(domain)){
            domain = super.getDomain();
        }
        return replacePropertyValueWithArgument(domain);
    }

    /**
     * Tell whether the default port for the specified protocol is used
     *
     * @return true if the default port number for the protocol is used, false otherwise
     */
    public boolean isProtocolDefaultPort() {
        int port;
        String portAsString = config.getPortAsString();
        if (existParameter(portAsString)){
            portAsString = replacePropertyValueWithArgument(portAsString.trim());
            try {
                port = Integer.parseInt(portAsString.trim());
            } catch (NumberFormatException e) {
                port = HTTPSampler.UNSPECIFIED_PORT;
            }
        }else {
            port = getPortIfSpecified();
        }
        final String protocol = getProtocol();
        boolean isDefaultHTTPPort = HTTPConstants.PROTOCOL_HTTP
                .equalsIgnoreCase(protocol)
                && port == HTTPConstants.DEFAULT_HTTP_PORT;
        boolean isDefaultHTTPSPort = HTTPConstants.PROTOCOL_HTTPS
                .equalsIgnoreCase(protocol)
                && port == HTTPConstants.DEFAULT_HTTPS_PORT;
        return port == UNSPECIFIED_PORT ||
                isDefaultHTTPPort ||
                isDefaultHTTPSPort;
    }

    // 端口号
    public int getPort(){
        int port;
        String portAsString = config.getPortAsString();
        if (existParameter(portAsString)){
            portAsString = replacePropertyValueWithArgument(portAsString.trim());
            try {
                port = Integer.parseInt(portAsString.trim());
            } catch (NumberFormatException e) {
                port = HTTPSampler.UNSPECIFIED_PORT;
            }
        }else {
            port = config.getPort();
        }
        if (port == HTTPSampler.UNSPECIFIED_PORT){  // 如果获取到当前端口号为0，则取HTTP请求默认值中的端口号
            port = super.getPort();
        }
        if (port == HTTPSampler.UNSPECIFIED_PORT) {  // 如果HTTP请求默认值也为0
            String protocol = getProtocol();
            if (HTTPConstants.PROTOCOL_HTTPS.equalsIgnoreCase(protocol)) {
                return HTTPConstants.DEFAULT_HTTPS_PORT;
            }
            if (!HTTPConstants.PROTOCOL_HTTP.equalsIgnoreCase(protocol)) {
                LOG.warn("Unexpected protocol: {}", protocol);
            }
            return HTTPConstants.DEFAULT_HTTP_PORT;
        }
        return port;
    }

    public String getMethod(){
        String method;
        method = config.getMethod();
        if (StringUtils.isBlank(method)){
            method = super.getMethod();
        }
        return replacePropertyValueWithArgument(method);
    }

    public String getPath(){
        String path;
        path = config.getPath();
        if (StringUtils.isBlank(path)){
            path = super.getPath();
        }
        return replacePropertyValueWithArgument(path);
    }

    public String getContentEncoding(){
        String ce;
        ce = config.getContentEncoding();
        if (StringUtils.isBlank(ce)){
            ce = super.getContentEncoding();
        }
        return replacePropertyValueWithArgument(ce);
    }

    // 参数
    public Arguments getArguments() {
        Arguments args;
        // 处理声明的参数
        Arguments newArgs = new Arguments();
        args = config.getArguments();
        if (args.getArgumentCount() == 0){
            args = super.getArguments();
        }
        for (JMeterProperty jMeterProperty : args) {
            HTTPArgument arg = (HTTPArgument) jMeterProperty.getObjectValue();
            HTTPArgument newArg = new HTTPArgument(
                    replacePropertyValueWithArgument(arg.getName()),
                    replacePropertyValueWithArgument(arg.getValue())
            );
            newArg.setMetaData(arg.getMetaData());
            newArg.setUseEquals(arg.isUseEquals());
            newArg.setContentType(replacePropertyValueWithArgument(arg.getContentType()));
            newArg.setAlwaysEncoded(arg.isAlwaysEncoded());  // 需要再次设置该属性
            newArgs.addArgument(newArg);
        }
        return newArgs;
    }

    // 自动重定向
    public boolean getAutoRedirects() {
        // 自动重定向直接获取配置组件(HTTP User Defined Element Configuration)中的数值，因为HTTP请求默认值中无该字段
        return config.getPropertyAsBoolean(AUTO_REDIRECTS);
    }

    // 跟随重定向
    public boolean getFollowRedirects() {
        return config.getPropertyAsBoolean(FOLLOW_REDIRECTS);
    }

    // 使用KeepAlive
    public boolean getUseKeepAlive() {
        return config.getPropertyAsBoolean(USE_KEEPALIVE);
    }

    // 对POST使用multipart / form-data
    public boolean getDoMultipart() {
        return config.getPropertyAsBoolean(DO_MULTIPART_POST, false);
    }

    // 与浏览器兼容的头
    public boolean getDoBrowserCompatibleMultipart() {
        return config.getPropertyAsBoolean(BROWSER_COMPATIBLE_MULTIPART, BROWSER_COMPATIBLE_MULTIPART_MODE_DEFAULT);
    }

    // 客户端实现类型
    public String getImplementation() {
        // ASyncSample 克隆体丢失普通字段，按需重新解析配置元件
        if (config == null) {
            ensureHeaderContext();
        }
        String implementation;
        implementation = config.getImplementation();
        if (StringUtils.isBlank(implementation)){
            implementation = super.getImplementation();
        }
        return implementation;
    }

    // 连接超时时间
    public int getConnectTimeout() {
        int ct;
        ct = config.getConnectTimeout();
        if (ct == 0){
            ct = super.getConnectTimeout();
        }
        return ct;
    }

    // 响应超时时间
    public int getResponseTimeout() {
        int rt;
        rt = config.getResponseTimeout();
        if (rt == 0){
            rt = super.getResponseTimeout();
        }
        return rt;
    }

    // 从HTML文件获取所有内含的资源
    public boolean isImageParser() {
        // 存在 HTTPUDConfiguration 和 HTTP请求默认值 组件同时存在的情况，优先使用config的属性
        if (config == null) {
            ensureHeaderContext();
        }
        return config.isImageParser() || super.isImageParser();
    }

    // 并行下载
    public boolean isConcurrentDwn() {  // TODO: 为啥不禁用会报错空指针异常?
        if (config == null) {  // testEnded 执行期间 config 成员为 null
            return super.isConcurrentDwn();
        } else {
            // 存在 HTTPUDConfiguration 和 HTTP请求默认值 组件同时存在的情况，优先使用config的属性
            return config.isConcurrentDwn() || super.isConcurrentDwn();
        }
    }

    // 并行下载数量
    public String getConcurrentPool() {
        String cp;
        cp = config.getConcurrentPool();
        if (cp.equals(HTTPUDConfigElement.CONCURRENT_POOL_DEFAULT)){
            cp = super.getConcurrentPool();
        }
        return cp;
    }

    // 网址必须匹配
    public String getEmbeddedUrlRE() {
        String embeddedUrlRE;
        embeddedUrlRE = config.getEmbeddedUrlRE();
        if (StringUtils.isBlank(embeddedUrlRE)){
            embeddedUrlRE = super.getEmbeddedUrlRE();
        }
        return embeddedUrlRE;
    }

    // 源地址类型
    public int getIpSourceType() {
        int ipSourceType;
        ipSourceType = config.getIpSourceType();
        if (ipSourceType == HTTPSampler.SOURCE_TYPE_DEFAULT){
            ipSourceType = super.getIpSourceType();
        }
        return ipSourceType;
    }

    // 源地址
    public String getIpSource() {
        String ipSource;
        ipSource = config.getIpSource();
        if (StringUtils.isBlank(ipSource)){
            ipSource = super.getIpSource();
        }
        return ipSource;
    }

    // 代理服务器Scheme
    public String getProxyScheme(){
        String proxyScheme;
        proxyScheme = config.getProxyScheme();
        if (StringUtils.isBlank(proxyScheme)){
            proxyScheme = super.getProxyScheme();
        }
        return proxyScheme;
    }

    // 代理服务器名称或IP
    public String getProxyHost() {
        String proxyHost;
        proxyHost = config.getProxyHost();
        if (StringUtils.isBlank(proxyHost)){
            proxyHost = super.getProxyHost();
        }
        return proxyHost;
    }

    // 代理服务器端口号
    public int getProxyPortInt() {
        int proxyPort;
        proxyPort = config.getProxyPortInt();
        if (0 == proxyPort){
            proxyPort = super.getProxyPortInt();
        }
        return proxyPort;
    }

    // 代理服务器用户名
    public String getProxyUser() {
        String proxyUser;
        proxyUser = config.getProxyUser();
        if (StringUtils.isBlank(proxyUser)){
            proxyUser = super.getProxyUser();
        }
        return proxyUser;
    }

    // 代理服务器密码
    public String getProxyPass() {
        String proxyPass;
        proxyPass = config.getProxyPass();
        if (StringUtils.isBlank(proxyPass)){
            proxyPass = super.getProxyPass();
        }
        return proxyPass;
    }

    // 保存响应为MD5哈希
    public boolean useMD5() {
        // ASyncSample 构造函数会在 clone() 之后立刻调用本方法，此时普通字段尚未恢复
        if (config == null) {
            try {
                ensureHeaderContext();
            } catch (RuntimeException ex) {
                LOG.warn("Cannot resolve HTTPUD configuration for useMD5, using defaults", ex);
                return super.useMD5();
            }
        }
        return config.useMD5() || super.useMD5();
    }

    // 文件上传
    public HTTPFileArg[] getHTTPFiles() {
        HTTPFileArg[] args = config.getHTTPFiles();
        HTTPFileArgs newArgs = new HTTPFileArgs();
        for (HTTPFileArg arg: args){
            HTTPFileArg newArg = new HTTPFileArg(
                replacePropertyValueWithArgument(arg.getPath()),
                replacePropertyValueWithArgument(arg.getParamName()),
                replacePropertyValueWithArgument(arg.getMimeType())
            );
            newArgs.addHTTPFileArg(newArg);
        }
        return newArgs.asArray();
    }
}

