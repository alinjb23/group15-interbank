package com.group15.interbank.api;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.config.annotation.WsConfigurer;
import org.springframework.ws.server.EndpointInterceptor;
import org.springframework.ws.soap.server.endpoint.interceptor.PayloadValidatingInterceptor;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;

import java.util.List;

/**
 * SOAP setup. The MessageDispatcherServlet is mapped to /ws/* (spring.webservices.path),
 * the WSDL is generated from the XSD at /ws/interbank.wsdl, and every request and response
 * is validated against the schema.
 */
@Configuration
public class WebServiceConfig implements WsConfigurer {

    public static final String NAMESPACE = "http://group15.com/interbank";

    @Bean
    public XsdSchema interbankSchema() {
        return new SimpleXsdSchema(new ClassPathResource("xsd/interbank.xsd"));
    }

    @Bean(name = "interbank")
    public DefaultWsdl11Definition interbankWsdl(XsdSchema interbankSchema) {
        DefaultWsdl11Definition wsdl = new DefaultWsdl11Definition();
        wsdl.setPortTypeName("InterbankPort");
        wsdl.setServiceName("InterbankService");
        wsdl.setLocationUri("/ws");
        wsdl.setTargetNamespace(NAMESPACE);
        wsdl.setSchema(interbankSchema);
        return wsdl;
    }

    @Bean
    public PayloadValidatingInterceptor payloadValidatingInterceptor(XsdSchema interbankSchema) {
        PayloadValidatingInterceptor interceptor = new PayloadValidatingInterceptor();
        interceptor.setXsdSchema(interbankSchema);
        interceptor.setValidateRequest(true);
        interceptor.setValidateResponse(true);
        return interceptor;
    }

    @Override
    public void addInterceptors(List<EndpointInterceptor> interceptors) {
        interceptors.add(payloadValidatingInterceptor(interbankSchema()));
    }
}
