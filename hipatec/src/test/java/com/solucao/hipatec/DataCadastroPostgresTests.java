package com.solucao.hipatec;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import com.solucao.hipatec.model.Mentora;
import com.solucao.hipatec.repository.MentoraRepository;
import jakarta.persistence.EntityManagerFactory;

@EnabledIfEnvironmentVariable(named="HIPATEC_CADASTRO_TEST_JDBC",matches="jdbc:postgresql://127\\.0\\.0\\.1:19857/hipatec_test_30112026")
class DataCadastroPostgresTests extends DataCadastroTests {
    private final String schema = "cadastro_" + java.util.UUID.randomUUID().toString().replace("-", "");
    private boolean criado;
    String base() { return System.getenv("HIPATEC_CADASTRO_TEST_JDBC"); }
    @Override String url() { return base()+"?currentSchema="+schema; }
    @Override String usuario() { return "postgres"; }
    @Override String driver() { return "org.postgresql.Driver"; }
    @Override void preparar(boolean upgrade) throws Exception {
        try(var c=DriverManager.getConnection(base(),usuario(),""); var s=c.createStatement()) {
            try(var r=s.executeQuery("select current_database(),current_setting('server_version')")) {
                assertTrue(r.next()); assertEquals("hipatec_test_30112026",r.getString(1)); assertTrue(r.getString(2).startsWith("18.3"));
            }
            s.execute("create schema "+schema); criado=true;
        }
        try(var c=DriverManager.getConnection(url(),usuario(),""); var s=c.createStatement()) {
            s.execute(Files.readString(Path.of("src/test/resources/integracao-real-legado.sql")));
            try(var files=Files.list(Path.of("../database/migrations"))) {
                for(var file:files.filter(p->p.toString().endsWith(".sql")).sorted().toList()) {
                    if(file.getFileName().toString().equals("20261130_mentora_data_cadastro.sql") && upgrade)
                        s.execute("insert into mentora(id,nome,email,senha,aprovada,versao_credenciais) values(900,'Legado','legacy@example.test','{bcrypt}fixture-preservada',false,0)");
                    s.execute(Files.readString(file));
                }
            }
            s.execute(Files.readString(Path.of("sql/vaga-autoria.sql")));
        }
    }
    @Override void verificarBulk(ConfigurableApplicationContext app,int id,Instant data,boolean upgrade) throws Exception {
        var emf=app.getBean(EntityManagerFactory.class);
        long count=app.getBean(MentoraRepository.class).count();
        for(int alvo : upgrade ? new int[]{id,900} : new int[]{id}) {
            for(String modo : new String[]{"jpql","criteria","native","upsert"}) {
                try(var em=emf.createEntityManager()) {
                    em.getTransaction().begin();
                    assertThrows(RuntimeException.class,()-> {
                        switch(modo) {
                            case "jpql" -> em.createQuery("update Mentora m set m.dataCadastro=:data where m.id=:id").setParameter("data",Instant.EPOCH).setParameter("id",alvo).executeUpdate();
                            case "criteria" -> {
                                var cb=em.getCriteriaBuilder();var u=cb.createCriteriaUpdate(Mentora.class);var m=u.from(Mentora.class);
                                u.set(m.<Instant>get("dataCadastro"),Instant.EPOCH).where(cb.equal(m.get("id"),alvo));em.createQuery(u).executeUpdate();
                            }
                            case "native" -> em.createNativeQuery("update mentora set data_cadastro=now() where id=?1").setParameter(1,alvo).executeUpdate();
                            case "upsert" -> em.createNativeQuery("insert into mentora(id) values(?1) on conflict(id) do update set data_cadastro=excluded.data_cadastro").setParameter(1,alvo).executeUpdate();
                        }
                    },modo);
                    em.getTransaction().rollback();
                }
                assertEquals(alvo==900?null:data,data(app.getBean(MentoraRepository.class).findById(alvo).orElseThrow()));
                assertEquals(count,app.getBean(MentoraRepository.class).count());
            }
        }
        var jdbc=app.getBean(JdbcTemplate.class);
        assertEquals(1,jdbc.update("update mentora set nome='Bulk permitido' where id=?",id));
        assertEquals(data,data(app.getBean(MentoraRepository.class).findById(id).orElseThrow()));
    }
    @Test void recusaGrafiasPreexistentesSemDuplicarOuAlterarValores() throws Exception {
        try(var c=DriverManager.getConnection(base(),usuario(),"");var st=c.createStatement()) {
            st.execute("create schema "+schema);criado=true;
        }
        try(var c=DriverManager.getConnection(url(),usuario(),"");var st=c.createStatement()) {
            for(String coluna : new String[]{"data_cadastro","dataCadastro","datacadastro"}) {
                String quoted="\""+coluna+"\"";
                st.execute("create table mentora(id integer,"+quoted+" timestamptz)");
                st.execute("insert into mentora values(1,'2001-02-03T04:05:06Z')");
                assertThrows(SQLException.class,()->st.execute(Files.readString(Path.of("../database/migrations/20261130_mentora_data_cadastro.sql"))));
                st.execute("ROLLBACK");
                try(var r=st.executeQuery("select "+quoted+" from mentora where id=1")) {
                    assertTrue(r.next()); assertEquals(Instant.parse("2001-02-03T04:05:06Z"),r.getTimestamp(1).toInstant());
                }
                try(var r=st.executeQuery("select count(*) from information_schema.columns where table_schema='"+schema+"' and table_name='mentora'")) {
                    assertTrue(r.next());assertEquals(2,r.getInt(1));
                }
                st.execute("drop table mentora");
            }
        }
    }
    @AfterEach void limpar() throws Exception {
        if(criado) try(var c=DriverManager.getConnection(base(),usuario(),"");var s=c.createStatement()) {s.execute("drop schema "+schema+" cascade");}
    }
}
