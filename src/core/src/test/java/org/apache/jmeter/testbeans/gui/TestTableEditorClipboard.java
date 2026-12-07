/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to you under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.jmeter.testbeans.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.apache.jorphan.gui.ObjectTableModel;
import org.apache.jorphan.reflect.Functor;
import org.junit.jupiter.api.Test;

/**
 * Regression test for "Add from clipboard" on tables with a Boolean column
 * (e.g. the ValuesAssert assertion). The clipboard only holds text, but the
 * column's setter takes a Boolean; passing the raw String used to fail with
 * "argument type mismatch" because the Functor caches the setter Method.
 */
public class TestTableEditorClipboard {

    /** Minimal stand-in for a table row with a Boolean-typed property. */
    public static class Row {
        private String name;
        private boolean enable;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public boolean isEnable() {
            return enable;
        }

        public void setEnable(Boolean enable) {
            this.enable = enable;
        }
    }

    private static ObjectTableModel newModel() {
        return new ObjectTableModel(
                new String[] { "name", "enable" },
                new Functor[] { new Functor("getName"), new Functor("isEnable") },
                new Functor[] { new Functor("setName"), new Functor("setEnable") },
                new Class<?>[] { String.class, Boolean.class });
    }

    @Test
    public void testPasteIntoBooleanColumn() {
        ObjectTableModel model = newModel();
        model.addRow(new Row());

        // A checkbox edit resolves the Functor to setEnable(Boolean) first.
        model.setValueAt(Boolean.TRUE, 0, 1);
        assertEquals(Boolean.TRUE, model.getValueAt(0, 1));

        // A paste must not feed the raw String to the cached Boolean setter.
        model.addRow(new Row());
        TableEditor.fillRowFromClipboard(model, new String[] { "row1", "false" });
        model.addRow(new Row());
        TableEditor.fillRowFromClipboard(model, new String[] { "row2", "true\r" });

        assertEquals("row1", model.getValueAt(1, 0));
        assertEquals(Boolean.FALSE, model.getValueAt(1, 1));
        assertEquals("row2", model.getValueAt(2, 0));
        assertEquals(Boolean.TRUE, model.getValueAt(2, 1));
    }

    @Test
    public void testPasteOnFreshModel() {
        // No Boolean value has passed through the Functor yet: without coercion
        // this fails with "Can't find method ...#setEnable(java.lang.String)".
        ObjectTableModel model = newModel();
        model.addRow(new Row());
        TableEditor.fillRowFromClipboard(model, new String[] { "row1", "true" });

        assertEquals("row1", model.getValueAt(0, 0));
        assertEquals(Boolean.TRUE, model.getValueAt(0, 1));
    }

    @Test
    public void testExtraClipboardColumnsAreIgnored() {
        ObjectTableModel model = newModel();
        model.addRow(new Row());
        TableEditor.fillRowFromClipboard(model, new String[] { "row1", "false", "extra" });

        assertEquals("row1", model.getValueAt(0, 0));
        assertEquals(Boolean.FALSE, model.getValueAt(0, 1));
    }
}
