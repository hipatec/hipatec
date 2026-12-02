package com.solucao.hipatec;

import com.solucao.hipatec.config.*;
import com.solucao.hipatec.controller.*;
import com.solucao.hipatec.service.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Laboratório de autenticação: persistência PostgreSQL real, sem fornecedores remotos ou mocks. */
public class SessaoRestritaLocal {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    @EnableAutoConfiguration(exclude=org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration.class)
    @EntityScan("com.solucao.hipatec.model")
    @EnableJpaRepositories("com.solucao.hipatec.repository")
    @Import({SecurityConfig.class, SessaoController.class, AdminController.class, AdminService.class, ContaService.class,
        EstudanteService.class, MentoraService.class, EstudanteController.class, MentoraController.class,
        CursoController.class, CursoService.class, MentoriaController.class, MentoriaService.class,
        EventoController.class, EventoService.class})
    static class Config {
        @Bean BCryptPasswordEncoder encoder() { return new BCryptPasswordEncoder(4); }
    }
    static org.springframework.context.ConfigurableApplicationContext iniciar(String url, int port) {
        return iniciar(url, port, false);
    }
    static org.springframework.context.ConfigurableApplicationContext iniciar(String url, int port, boolean secure) {
        if (!url.matches("jdbc:postgresql://127\\.0\\.0\\.1:(19839/hipatec_test_4261126|19841/hipatec_test_6261126|19847/hipatec_test_7261126)\\?currentSchema=block4_[a-z0-9]+"))
            throw new IllegalArgumentException("Somente banco e schema descartáveis do bloco4.");
        return new SpringApplication(Config.class).run(
            "--spring.config.location=optional:classpath:/block4-isolated.properties",
            "--spring.datasource.url=" + url, "--spring.datasource.username=postgres", "--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.postgresql.Driver", "--spring.jpa.hibernate.ddl-auto=validate",
            "--server.address=127.0.0.1", "--server.port=" + port,
            "--server.servlet.session.cookie.secure=" + secure, "--server.servlet.session.cookie.same-site=" + (secure ? "none" : "lax"),
            "--hipatec.frontend-origin=http://localhost:15024,http://127.0.0.1:15024",
            "--hipatec.firebase.enabled=false", "--hipatec.posts.enabled=false",
            "--hipatec.recuperacao-senha.url=http://localhost:15024/redefinir-senha", "--hipatec.mail.from=synthetic@example.test");
    }
    /** Seed explícito, falha se o schema já existe. Nunca restaura nem ressemeia um banco ativo. */
    public static void main(String[] args) throws Exception {
        String url=System.getenv("HIPATEC_BLOCK4_JDBC");
        String prefixo="jdbc:postgresql://127.0.0.1:19839/hipatec_test_4261126?currentSchema=";
        if(url==null || !url.startsWith(prefixo) || !url.substring(prefixo.length()).matches("block4_[a-z0-9]+"))
            throw new IllegalArgumentException("Banco/schema descartável obrigatório");
        if(args.length==1 && args[0].equals("--seed")) {
            String schema=url.substring(prefixo.length());
            try(var c=java.sql.DriverManager.getConnection(prefixo.substring(0,prefixo.indexOf('?')),"postgres",""); var st=c.createStatement()) {
                st.execute("CREATE SCHEMA "+schema); st.execute("SET search_path TO "+schema);
                st.execute(java.nio.file.Files.readString(java.nio.file.Path.of("src/test/resources/integracao-real-legado.sql")));
                try(var paths=java.nio.file.Files.list(java.nio.file.Path.of("../database/migrations"))) {
                    for(var f:paths.filter(f->f.toString().endsWith(".sql")).sorted().toList()) st.execute(java.nio.file.Files.readString(f));
                }
                st.execute(java.nio.file.Files.readString(java.nio.file.Path.of("sql/vaga-autoria.sql")));
                String hash="{bcrypt}"+new BCryptPasswordEncoder(4).encode("SinteticaBlock4!");
                int admin;
                try(var q=c.prepareStatement("insert into administrador(email,senha) values ('admin-block4@example.test',?) returning id")) {
                    q.setString(1,hash); try(var r=q.executeQuery()) {r.next();admin=r.getInt(1);}
                }
                for(String estado:java.util.List.of("pendente","recusada","revogada","aprovada")) {
                    int id; String email=estado+"-block4@example.test";
                    try(var q=c.prepareStatement("insert into mentora(nome,email,senha,aprovada,versao_credenciais) values (?,?,?,?,0) returning id")) {
                        q.setString(1,"Sintética "+estado);q.setString(2,email);q.setString(3,hash);q.setBoolean(4,estado.equals("aprovada"));
                        try(var r=q.executeQuery()) {r.next();id=r.getInt(1);}
                    }
                    try(var q=c.prepareStatement("insert into perfil(id_mentora,usuario,usuario_identidade,email_identidade) values (?,?,?,?)")) {
                        q.setInt(1,id);q.setString(2,estado+"block4");q.setString(3,estado+"block4");q.setString(4,email);q.executeUpdate();
                    }
                    if(!estado.equals("pendente")) {
                        String acao=estado.equals("recusada")?"RECUSAR":estado.equals("revogada")?"REVOGAR":"APROVAR";
                        st.executeUpdate("insert into decisao_mentora(mentora_id,administrador_id,acao,motivo) values ("+id+","+admin+",'"+acao+"','Fixture sintética BLOCO4')");
                    }
                    System.out.println("SYNTHETIC mentoras "+email+" id="+id);
                }
            }
            return;
        }
        iniciar(url,19024);
    }
}
