package com.solucao.hipatec;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvidenciaMigrationTests {
    @Test void ampliaColunasEPreservaEvidenciaLegada() throws Exception {
        try (var c = java.sql.DriverManager.getConnection("jdbc:h2:mem:migracaoEvidencia;MODE=PostgreSQL", "sa", "")) {
            var st = c.createStatement();
            for (String tabela : java.util.List.of("moderacao", "denuncia")) {
                st.execute("CREATE TABLE " + tabela + "(id INT PRIMARY KEY, evidencia VARCHAR(5000))");
                st.execute("INSERT INTO " + tabela + " VALUES(1, 'evidência legada')");
            }
            String sql = java.nio.file.Files.readString(java.nio.file.Path.of("../database/migrations/20261115_evidencia_integral.sql"));
            st.execute(sql);
            for (String tabela : java.util.List.of("moderacao", "denuncia")) {
                try (var rs = st.executeQuery("SELECT evidencia FROM " + tabela + " WHERE id=1")) {
                    assertTrue(rs.next()); assertEquals("evidência legada", rs.getString(1));
                }
                try (var ps = c.prepareStatement("INSERT INTO " + tabela + " (id, evidencia) VALUES(2, ?)")) {
                    ps.setString(1, "\"\\😀".repeat(5000)); assertEquals(1, ps.executeUpdate());
                }
            }
        }
    }
}
