package com.solucao.hipatec;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class EventosModoMigrationTests {
 @Test void zeroLegadoNaoViraIlimitadoENaoPerdeInscricoes() throws Exception {
  try(var c=java.sql.DriverManager.getConnection("jdbc:h2:mem:eventosMigration;MODE=PostgreSQL","sa","")) {
   var s=c.createStatement();s.execute("CREATE TABLE evento(id BIGINT PRIMARY KEY,capacidade INT NOT NULL); CREATE TABLE inscricao_evento(evento_id BIGINT,perfil_id INT,status VARCHAR(20)); INSERT INTO evento VALUES(1,0),(2,3); INSERT INTO inscricao_evento VALUES(2,7,'ATIVA')");
   s.execute(java.nio.file.Files.readString(java.nio.file.Path.of("../database/migrations/20261115_eventos_modo_capacidade.sql")));
   try(var r=s.executeQuery("SELECT * FROM evento ORDER BY id")){assertTrue(r.next());assertEquals("FECHADA",r.getString("modo_capacidade"));assertEquals(0,r.getInt("capacidade"));assertTrue(r.next());assertEquals("LIMITADA",r.getString("modo_capacidade"));assertEquals(3,r.getInt("capacidade"));}
   try(var r=s.executeQuery("SELECT * FROM inscricao_evento")){assertTrue(r.next());assertEquals(2,r.getLong(1));assertEquals(7,r.getInt(2));assertEquals("ATIVA",r.getString(3));assertFalse(r.next());}
   assertThrows(java.sql.SQLException.class,()->s.execute("UPDATE evento SET modo_capacidade='SEM_LIMITE' WHERE id=2"));
   s.execute("UPDATE evento SET modo_capacidade='SEM_LIMITE',capacidade=0 WHERE id=2");
  }
 }
}
