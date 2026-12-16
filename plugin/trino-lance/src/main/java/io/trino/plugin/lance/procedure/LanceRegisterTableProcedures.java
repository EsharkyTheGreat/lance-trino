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
package io.trino.plugin.lance.procedure;

import com.google.common.collect.ImmutableList;
import com.google.inject.Inject;
import com.google.inject.Provider;
import io.trino.plugin.lance.LanceMetadata;
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.procedure.Procedure;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import static io.trino.spi.type.VarcharType.VARCHAR;
import static java.util.Objects.requireNonNull;

/**
 * {@code CALL <catalog>.system.register_table(schema_name, table_name, table_location)} adds an existing
 * Lance dataset to the catalog; {@code CALL <catalog>.system.unregister_table(schema_name, table_name)}
 * removes the catalog entry and keeps the data. Named like the Iceberg connector's procedures.
 */
public final class LanceRegisterTableProcedures
{
    private LanceRegisterTableProcedures() {}

    private static MethodHandle handle(Class<?> owner, String name, MethodType type)
    {
        try {
            return MethodHandles.lookup().findVirtual(owner, name, type);
        }
        catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    public static class RegisterTable
            implements Provider<Procedure>
    {
        private static final MethodHandle REGISTER_TABLE = handle(RegisterTable.class, "registerTable",
                MethodType.methodType(void.class, ConnectorSession.class, String.class, String.class, String.class));

        private final LanceMetadata metadata;

        @Inject
        public RegisterTable(LanceMetadata metadata)
        {
            this.metadata = requireNonNull(metadata, "metadata is null");
        }

        @Override
        public Procedure get()
        {
            return new Procedure(
                    "system",
                    "register_table",
                    ImmutableList.of(
                            new Procedure.Argument("SCHEMA_NAME", VARCHAR),
                            new Procedure.Argument("TABLE_NAME", VARCHAR),
                            new Procedure.Argument("TABLE_LOCATION", VARCHAR)),
                    REGISTER_TABLE.bindTo(this));
        }

        public void registerTable(ConnectorSession session, String schemaName, String tableName, String tableLocation)
        {
            ClassLoader previous = Thread.currentThread().getContextClassLoader();
            Thread.currentThread().setContextClassLoader(getClass().getClassLoader());
            try {
                metadata.registerTable(session, requireNonNull(schemaName, "schema_name is null"),
                        requireNonNull(tableName, "table_name is null"), requireNonNull(tableLocation, "table_location is null"));
            }
            finally {
                Thread.currentThread().setContextClassLoader(previous);
            }
        }
    }

    public static class UnregisterTable
            implements Provider<Procedure>
    {
        private static final MethodHandle UNREGISTER_TABLE = handle(UnregisterTable.class, "unregisterTable",
                MethodType.methodType(void.class, ConnectorSession.class, String.class, String.class));

        private final LanceMetadata metadata;

        @Inject
        public UnregisterTable(LanceMetadata metadata)
        {
            this.metadata = requireNonNull(metadata, "metadata is null");
        }

        @Override
        public Procedure get()
        {
            return new Procedure(
                    "system",
                    "unregister_table",
                    ImmutableList.of(
                            new Procedure.Argument("SCHEMA_NAME", VARCHAR),
                            new Procedure.Argument("TABLE_NAME", VARCHAR)),
                    UNREGISTER_TABLE.bindTo(this));
        }

        public void unregisterTable(ConnectorSession session, String schemaName, String tableName)
        {
            ClassLoader previous = Thread.currentThread().getContextClassLoader();
            Thread.currentThread().setContextClassLoader(getClass().getClassLoader());
            try {
                metadata.unregisterTable(session, requireNonNull(schemaName, "schema_name is null"),
                        requireNonNull(tableName, "table_name is null"));
            }
            finally {
                Thread.currentThread().setContextClassLoader(previous);
            }
        }
    }
}
