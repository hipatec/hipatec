package com.solucao.hipatec;

import com.google.firebase.*;
import com.google.auth.oauth2.*;
import com.solucao.hipatec.controller.*;
import com.solucao.hipatec.service.*;
import org.springframework.context.annotation.Import;
import org.springframework.boot.SpringApplication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Synthetic integrated lab. Explicit first seed fails if schema already exists. Serve never seeds. */
public class Block6Laboratorio {
    static final String BASE="jdbc:postgresql://127.0.0.1:19841/hipatec_test_6261126";
    static final String SCHEMA="block6_laboratorio";
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    @Import({IntegracaoRealLocal.Config.class,VagaController.class,VagaService.class,CapaController.class,CapaService.class})
    static class Config {}
    public static void main(String[] args) throws Exception {
        if(args.length!=1 || !Set.of("--seed","--serve").contains(args[0])) throw new IllegalArgumentException("--seed or --serve");
        if(args[0].equals("--seed")) { seed();return; }
        if(!"127.0.0.1:18924".equals(System.getenv("FIREBASE_DATABASE_EMULATOR_HOST"))) throw new IllegalArgumentException("Only owned emulator18924");
        FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(GoogleCredentials.create(new AccessToken("owner",new java.util.Date(Long.MAX_VALUE))))
            .setProjectId("demo-block6-lab").setDatabaseUrl("http://127.0.0.1:18924?ns=demo-block6-lab").build());
        new SpringApplication(Config.class).run(
            "--spring.config.location=optional:classpath:/block6-isolated.properties",
            "--spring.datasource.url="+BASE+"?currentSchema="+SCHEMA,
            "--spring.datasource.username=postgres","--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.postgresql.Driver","--spring.jpa.hibernate.ddl-auto=validate",
            "--server.address=127.0.0.1","--server.port=19026",
            "--server.servlet.session.cookie.secure=false","--server.servlet.session.cookie.same-site=lax",
            "--hipatec.frontend-origin=http://localhost:15026,http://127.0.0.1:15026",
            "--hipatec.firebase.enabled=false","--hipatec.posts.enabled=false");
    }
    static void seed() throws Exception {
        try(var c=DriverManager.getConnection(BASE,"postgres","");var s=c.createStatement()) {
            c.setAutoCommit(false);
            s.execute("CREATE SCHEMA "+SCHEMA);s.execute("SET search_path TO "+SCHEMA);
            s.execute(Files.readString(Path.of("src/test/resources/integracao-real-legado.sql")));
            try(var files=Files.list(Path.of("../database/migrations"))) {
                for(var file:files.filter(p->p.toString().endsWith(".sql")).sorted().toList()) s.execute(Files.readString(file));
            }
            s.execute(Files.readString(Path.of("sql/vaga-autoria.sql")));
            String hash="{bcrypt}"+new BCryptPasswordEncoder(4).encode("SinteticaBlock6!");
            try(var q=c.prepareStatement("insert into administrador(email,senha) values ('admin-block6@example.test',?)")) {q.setString(1,hash);q.executeUpdate();}
            for(String estado:List.of("pendente","aprovada")) {
                int id;
                try(var q=c.prepareStatement("insert into mentora(nome,email,senha,aprovada,versao_credenciais) values (?,?,?,?,0) returning id")) {
                    q.setString(1,"Sintética "+estado);q.setString(2,estado+"-block6@example.test");q.setString(3,hash);q.setBoolean(4,estado.equals("aprovada"));
                    try(var r=q.executeQuery()){r.next();id=r.getInt(1);}
                }
                try(var q=c.prepareStatement("insert into perfil(id_mentora,usuario,usuario_identidade,email_identidade) values (?,?,?,?)")) {
                    q.setInt(1,id);q.setString(2,estado+"block6");q.setString(3,estado+"block6");q.setString(4,estado+"-block6@example.test");q.executeUpdate();
                }
            }
            for(String nome:List.of("estudante","legado")) {
                int id;
                try(var q=c.prepareStatement("insert into estudante(nome,email,senha,data_nascimento,versao_credenciais) values (?,?,?,?,0) returning id")) {
                    q.setString(1,"Sintética "+nome);q.setString(2,nome+"-block6@example.test");q.setString(3,hash);
                    q.setDate(4,nome.equals("legado")?null:java.sql.Date.valueOf("2000-01-01"));
                    try(var r=q.executeQuery()){r.next();id=r.getInt(1);}
                }
                try(var q=c.prepareStatement("insert into perfil(id_estudante,usuario,usuario_identidade,email_identidade) values (?,?,?,?)")) {
                    q.setInt(1,id);q.setString(2,nome+"block6");q.setString(3,nome+"block6");q.setString(4,nome+"-block6@example.test");q.executeUpdate();
                }
            }
            c.commit();
        }
        System.out.println("BLOCO6: schema novo e fixtures sintéticas criados. Nenhum seed no --serve.");
    }
}
