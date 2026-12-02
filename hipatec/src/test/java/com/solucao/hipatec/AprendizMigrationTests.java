package com.solucao.hipatec;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AprendizMigrationTests {
 @Test void preservaLegadoESeparaIdentidades() throws Exception {
  try(var c=java.sql.DriverManager.getConnection("jdbc:h2:mem:aprendizMigration;MODE=PostgreSQL","sa","")) {
   var s=c.createStatement();
   s.execute("CREATE TABLE estudante(id INT PRIMARY KEY); CREATE TABLE mentora(id INT PRIMARY KEY); INSERT INTO estudante VALUES(7); INSERT INTO mentora VALUES(7)");
   s.execute("CREATE TABLE inscricao_curso(id INT PRIMARY KEY, curso_id INT, estudante_id INT NOT NULL REFERENCES estudante(id), criada_em TIMESTAMP, UNIQUE(curso_id,estudante_id)); CREATE TABLE progresso_curso(id INT PRIMARY KEY, aula_id INT, estudante_id INT NOT NULL REFERENCES estudante(id), concluida_em TIMESTAMP, UNIQUE(aula_id,estudante_id))");
   s.execute("INSERT INTO inscricao_curso VALUES(1,11,7,TIMESTAMP '2026-11-01 10:00:00'); INSERT INTO progresso_curso VALUES(2,22,7,TIMESTAMP '2026-11-02 10:00:00')");
   s.execute(java.nio.file.Files.readString(java.nio.file.Path.of("../database/migrations/20261115_cursos_mentora_aprendiz.sql")));
   for(String tabela:java.util.List.of("inscricao_curso","progresso_curso")) {
    try(var r=s.executeQuery("SELECT * FROM "+tabela)) { assertTrue(r.next()); assertEquals(7,r.getInt("estudante_id")); assertNull(r.getObject("mentora_id")); assertNotNull(r.getObject(4)); }
    String coluna=tabela.equals("inscricao_curso")?"curso_id":"aula_id"; int alvo=tabela.equals("inscricao_curso")?11:22;
    s.execute("INSERT INTO "+tabela+"(id,"+coluna+",mentora_id) VALUES(3,"+alvo+",7)");
    assertThrows(java.sql.SQLException.class,()->s.execute("INSERT INTO "+tabela+"(id,"+coluna+",mentora_id) VALUES(4,"+alvo+",7)"));
    assertThrows(java.sql.SQLException.class,()->s.execute("INSERT INTO "+tabela+"(id,"+coluna+",mentora_id,estudante_id) VALUES(5,99,7,7)"));
    assertThrows(java.sql.SQLException.class,()->s.execute("INSERT INTO "+tabela+"(id,"+coluna+") VALUES(6,99)"));
   }
  }
 }
}
