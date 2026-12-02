package com.solucao.hipatec;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class TiposAulaMigrationTests {
 @Test void preservaTextoLinkIdsEProgressoSemInferirFormato() throws Exception {
  try(var c=java.sql.DriverManager.getConnection("jdbc:h2:mem:tiposMigration;MODE=PostgreSQL","sa","")) {
   var s=c.createStatement();
   s.execute("CREATE TABLE aula_curso(id INT PRIMARY KEY, texto VARCHAR(20000), link VARCHAR(2000)); CREATE TABLE progresso_curso(aula_id INT, estudante_id INT); INSERT INTO aula_curso VALUES(1,'Texto',NULL),(2,'Texto e link','https://example.test/a.pdf'),(3,NULL,'https://example.test/video'),(4,' ',NULL),(5,'Texto com link em branco','  '); INSERT INTO progresso_curso VALUES(2,7)");
   s.execute(java.nio.file.Files.readString(java.nio.file.Path.of("../database/migrations/20261115_aulas_tipo.sql")));
   try(var r=s.executeQuery("SELECT * FROM aula_curso ORDER BY id")) {
    assertTrue(r.next());assertEquals("TEXTO",r.getString("tipo"));assertEquals("Texto",r.getString("texto"));
    assertTrue(r.next());assertEquals("LEGADO",r.getString("tipo"));assertEquals("Texto e link",r.getString("texto"));assertEquals("https://example.test/a.pdf",r.getString("link"));
    assertTrue(r.next());assertEquals("LEGADO",r.getString("tipo"));assertNull(r.getString("texto"));
    assertTrue(r.next());assertEquals("LEGADO",r.getString("tipo"));
    assertTrue(r.next());assertEquals("LEGADO",r.getString("tipo"));assertEquals("  ",r.getString("link"));
   }
   try(var r=s.executeQuery("SELECT * FROM progresso_curso")) {assertTrue(r.next());assertEquals(2,r.getInt(1));assertEquals(7,r.getInt(2));assertFalse(r.next());}
   assertThrows(java.sql.SQLException.class,()->s.execute("UPDATE aula_curso SET tipo='OUTRO' WHERE id=1"));
  }
 }
}
