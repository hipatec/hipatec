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
public class Block7Laboratorio {
    static final String BASE="jdbc:postgresql://127.0.0.1:19847/hipatec_test_7261126";
    static final String SCHEMA="block7_laboratorio";
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    @Import({IntegracaoRealLocal.Config.class,VagaController.class,VagaService.class,CapaController.class,CapaService.class})
    static class Config {}
    public static void main(String[] args) throws Exception {
        if(args.length!=1 || !Set.of("--seed","--serve").contains(args[0])) throw new IllegalArgumentException("--seed or --serve");
        if(args[0].equals("--seed")) { seed();return; }
        if(!"127.0.0.1:18927".equals(System.getenv("FIREBASE_DATABASE_EMULATOR_HOST"))) throw new IllegalArgumentException("Only owned emulator18927");
        FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(GoogleCredentials.create(new AccessToken("owner",new java.util.Date(Long.MAX_VALUE))))
            .setProjectId("demo-block7-lab").setDatabaseUrl("http://127.0.0.1:18927?ns=demo-block7-lab").build());
        new SpringApplication(Config.class).run(
            "--spring.config.location=optional:classpath:/block7-isolated.properties",
            "--spring.datasource.url="+BASE+"?currentSchema="+SCHEMA,
            "--spring.datasource.username=postgres","--spring.datasource.password=",
            "--spring.datasource.driver-class-name=org.postgresql.Driver","--spring.jpa.hibernate.ddl-auto=validate",
            "--server.address=127.0.0.1","--server.port=19027",
            "--server.servlet.session.cookie.secure=false","--server.servlet.session.cookie.same-site=lax",
            "--hipatec.frontend-origin=http://localhost:15027,http://127.0.0.1:15027",
            "--hipatec.materiais.diretorio=/home/rosa/.hermes/cache/scratch/hipatec-block7/library",
            "--hipatec.uploads.diretorio=/home/rosa/.hermes/cache/scratch/hipatec-block7/private-materials",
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
            String hash="{bcrypt}"+new BCryptPasswordEncoder(4).encode("SinteticaBlock7!");
            try(var q=c.prepareStatement("insert into administrador(email,senha) values ('admin-block7@example.test',?)")) {q.setString(1,hash);q.executeUpdate();}
            for(String estado:List.of("pendente","aprovada")) {
                int id;
                try(var q=c.prepareStatement("insert into mentora(nome,email,senha,aprovada,versao_credenciais) values (?,?,?,?,0) returning id")) {
                    q.setString(1,"Sintética "+estado);q.setString(2,estado+"-block7@example.test");q.setString(3,hash);q.setBoolean(4,estado.equals("aprovada"));
                    try(var r=q.executeQuery()){r.next();id=r.getInt(1);}
                }
                try(var q=c.prepareStatement("insert into perfil(id_mentora,usuario,usuario_identidade,email_identidade) values (?,?,?,?)")) {
                    q.setInt(1,id);q.setString(2,estado+"block7");q.setString(3,estado+"block7");q.setString(4,estado+"-block7@example.test");q.executeUpdate();
                }
            }
            for(String nome:List.of("estudante","legado","naoinscrita","cancelada")) {
                int id;
                try(var q=c.prepareStatement("insert into estudante(nome,email,senha,data_nascimento,versao_credenciais) values (?,?,?,?,0) returning id")) {
                    q.setString(1,"Sintética "+nome);q.setString(2,nome+"-block7@example.test");q.setString(3,hash);
                    q.setDate(4,nome.equals("legado")?null:java.sql.Date.valueOf("2000-01-01"));
                    try(var r=q.executeQuery()){r.next();id=r.getInt(1);}
                }
                try(var q=c.prepareStatement("insert into perfil(id_estudante,usuario,usuario_identidade,email_identidade) values (?,?,?,?)")) {
                    q.setInt(1,id);q.setString(2,nome+"block7");q.setString(3,nome+"block7");q.setString(4,nome+"-block7@example.test");q.executeUpdate();
                }
            }
            c.commit();
        }
        System.out.println("BLOCO7: schema novo e fixtures sintéticas criados. Nenhum seed no --serve.");
    }
}
