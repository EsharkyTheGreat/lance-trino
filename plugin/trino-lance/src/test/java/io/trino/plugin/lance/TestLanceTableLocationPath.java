/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.trino.plugin.lance;

import io.trino.testing.AbstractTestQueryFramework;
import io.trino.testing.QueryRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS;

/**
 * lance.table-location=path with the directory namespace (manifest mode): new tables are written at
 * {@code <root>/<namespace levels>/<table>.lance} and registered in {@code __manifest}.
 */
@TestInstance(PER_CLASS)
public class TestLanceTableLocationPath
        extends AbstractTestQueryFramework
{
    private Path root;

    @Override
    protected QueryRunner createQueryRunner()
            throws Exception
    {
        root = Files.createTempDirectory("lance-table-location-path");
        root.toFile().deleteOnExit();
        return LanceQueryRunner.builder()
                .addConnectorProperty("lance.root", root.toString())
                .addConnectorProperty("lance.single_level_ns", "false")
                .addConnectorProperty("lance.nested-namespace-enabled", "true")
                .addConnectorProperty("lance.dir_listing_enabled", "false")
                .addConnectorProperty("lance.table-location", "path")
                .build();
    }

    @Test
    public void testAllOperations()
    {
        assertUpdate("CREATE SCHEMA lance.ra");
        assertUpdate("CREATE SCHEMA lance.\"ra.bcbssc\"");

        // CREATE TABLE: dataset at <root>/ra/bcbssc/changes.lance, entry in __manifest
        assertUpdate("CREATE TABLE lance.\"ra.bcbssc\".changes (id BIGINT, name VARCHAR)");
        assertThat(root.resolve("ra/bcbssc/changes.lance/_versions")).isDirectory();
        assertUpdate("INSERT INTO lance.\"ra.bcbssc\".changes VALUES (1, 'a'), (2, 'b')", 2);
        assertQuery("SELECT id, name FROM lance.\"ra.bcbssc\".changes", "VALUES (1, 'a'), (2, 'b')");

        // CTAS
        assertUpdate("CREATE TABLE lance.\"ra.bcbssc\".ctas AS SELECT * FROM lance.\"ra.bcbssc\".changes", 2);
        assertThat(root.resolve("ra/bcbssc/ctas.lance/_versions")).isDirectory();
        assertQuery("SELECT count(*) FROM lance.\"ra.bcbssc\".ctas", "VALUES 2");

        // Row changes and schema changes
        assertUpdate("UPDATE lance.\"ra.bcbssc\".changes SET name = 'z' WHERE id = 2", 1);
        assertUpdate("DELETE FROM lance.\"ra.bcbssc\".changes WHERE id = 1", 1);
        assertUpdate("ALTER TABLE lance.\"ra.bcbssc\".changes ADD COLUMN extra VARCHAR");
        assertUpdate("ALTER TABLE lance.\"ra.bcbssc\".changes RENAME COLUMN extra TO note");
        assertQuery("SELECT id, name, note FROM lance.\"ra.bcbssc\".changes", "VALUES (2, 'z', NULL)");

        // A second CREATE over existing data is refused (it would overwrite it)
        assertUpdate("CALL lance.system.unregister_table('ra.bcbssc', 'ctas')");
        assertThat(root.resolve("ra/bcbssc/ctas.lance")).isDirectory();
        assertQueryFails("CREATE TABLE lance.\"ra.bcbssc\".ctas (id BIGINT)", ".*already exists at.*register_table.*");

        // register_table: relative to lance.root, or absolute
        assertUpdate("CALL lance.system.register_table('ra.bcbssc', 'ctas', 'ra/bcbssc/ctas.lance')");
        assertQuery("SELECT count(*) FROM lance.\"ra.bcbssc\".ctas", "VALUES 2");
        assertUpdate("CALL lance.system.register_table('ra', 'ctas_abs', '" + root.resolve("ra/bcbssc/ctas.lance") + "')");
        assertQuery("SELECT count(*) FROM lance.ra.ctas_abs", "VALUES 2");
        assertUpdate("CALL lance.system.unregister_table('ra', 'ctas_abs')");
        assertQueryFails("CALL lance.system.register_table('ra', 'nothing', 'ra/none.lance')", ".*No Lance dataset at.*");

        // RENAME TABLE moves the entry; the data stays
        assertUpdate("ALTER TABLE lance.\"ra.bcbssc\".ctas RENAME TO lance.ra.moved");
        assertQuery("SELECT count(*) FROM lance.ra.moved", "VALUES 2");
        assertThat(computeActual("SHOW TABLES FROM lance.\"ra.bcbssc\"").getOnlyColumnAsSet()).containsExactly("changes");

        // DROP TABLE removes the entry and the data
        assertUpdate("DROP TABLE lance.ra.moved");
        assertThat(root.resolve("ra/bcbssc/ctas.lance")).doesNotExist();
        assertUpdate("DROP TABLE lance.\"ra.bcbssc\".changes");
        assertThat(root.resolve("ra/bcbssc/changes.lance")).doesNotExist();
        assertThat(computeActual("SHOW TABLES FROM lance.\"ra.bcbssc\"").getRowCount()).isZero();

        assertUpdate("DROP SCHEMA lance.\"ra.bcbssc\"");
        assertUpdate("DROP SCHEMA lance.ra");
    }
}
