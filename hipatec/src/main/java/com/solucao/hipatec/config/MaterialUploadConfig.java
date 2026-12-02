package com.solucao.hipatec.config;

import com.solucao.hipatec.service.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Separate servlet: the existing dispatcher retains its 5 MiB multipart parser. */
@Configuration(proxyBeanMethods=false)
@Import({MaterialUploadService.class,MaterialUploadStorage.class})
public class MaterialUploadConfig {
    @Bean ServletRegistrationBean<HttpServlet> materialUploadServlet(MaterialUploadService service) {
        var servlet=new HttpServlet() {
            @Override protected void service(HttpServletRequest req,HttpServletResponse res)throws IOException {
                res.setHeader("Cache-Control","private, no-store");res.setHeader("X-Content-Type-Options","nosniff");res.setContentType("application/json");
                try {
                    var params=new HashMap<String,String>();
                    for(String pair:Objects.toString(req.getQueryString(),"").split("&")) {
                        String[] p=pair.split("=",2);if(p.length!=2 || params.put(URLDecoder.decode(p[0],StandardCharsets.UTF_8),URLDecoder.decode(p[1],StandardCharsets.UTF_8))!=null)throw new IllegalArgumentException();
                    }
                    int course=Integer.parseInt(params.get("curso"));String intention=params.get("intencao");
                    MaterialUploadStorage.Receipt result;
                    if(req.getMethod().equals("GET")) result=service.status(course,intention);
                    else if(req.getMethod().equals("POST")) {
                        long version=Long.parseLong(params.get("versao"));String type=params.get("tipo");
                        service.authorize(course,version,true); // before multipart parsing or persistent file writes
                        if("conciliar".equals(params.get("acao"))){res.getWriter().write(new tools.jackson.databind.ObjectMapper().writeValueAsString(service.reconcile(course)));return;}
                        var parts=req.getParts();if(parts.size()!=1)throw new IllegalArgumentException();var part=parts.iterator().next();
                        try {
                            int limit=("PDF".equals(type)?10:32)*1024*1024;
                            if(!part.getName().equals("arquivo") || part.getSize()==0)throw new IllegalArgumentException();
                            if(part.getSize()>limit){res.setStatus(413);return;}
                            String mime="PDF".equals(type)?"application/pdf":"video/mp4";
                            if(!mime.equals(part.getContentType())){res.setStatus(415);return;}
                            byte[] bytes;try(var in=part.getInputStream()){bytes=in.readNBytes(limit+1);}
                            result=service.upload(course,version,intention,type,params.get("sha256"),bytes);
                        } finally {for(var p:parts)p.delete();}
                    } else {res.setStatus(405);return;}
                    res.getWriter().write(new tools.jackson.databind.ObjectMapper().writeValueAsString(result));
                } catch(ResponseStatusException e){res.setStatus(e.getStatusCode().value());res.getWriter().write(new tools.jackson.databind.ObjectMapper().writeValueAsString(Map.of("message",Objects.toString(e.getReason(),"Operação recusada."))));}
                catch(IllegalStateException e){res.setStatus(413);}
                catch(IllegalArgumentException e){res.setStatus(400);}
                catch(ServletException e){res.setStatus(400);}
            }
        };
        var registration=new ServletRegistrationBean<HttpServlet>(servlet,"/material-upload");
        registration.setName("materialUpload");
        registration.setMultipartConfig(new MultipartConfigElement("",32L*1024*1024,33L*1024*1024,0));
        return registration;
    }
}
