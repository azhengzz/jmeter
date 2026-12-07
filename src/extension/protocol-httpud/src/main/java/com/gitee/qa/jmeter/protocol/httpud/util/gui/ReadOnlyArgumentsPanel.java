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

package com.gitee.qa.jmeter.protocol.httpud.util.gui;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JTable;

/**
 * 5.1.1 曾在 org.apache.jmeter.config.gui.ArgumentsPanel 上定制 setReadOnly()；5.6.3 原生类移除了
 * 该方法及其剪贴板按钮访问器，导致只读预览面板里的表格与按钮仍可交互。
 * 这里在扩展模块内按组件树补回等价行为，不改核心代码。
 *
 * <p>注意：{@code ArgumentsPanel.checkButtonsStatus()} 会在每次 configure()
 * 之后重新启用部分按钮，因此只读面板须在 configure() 之后再次调用 {@link #setReadOnly(Component)}。
 */
public final class ReadOnlyArgumentsPanel {

    private ReadOnlyArgumentsPanel() {
    }

    /** 禁用表格与全部按钮，使只读预览无法编辑或增删行。 */
    public static void setReadOnly(Component panel) {
        for (Component component : collect(panel)) {
            if (component instanceof JTable) {
                JTable table = (JTable) component;
                table.setEnabled(false);
                // 右键菜单不在组件树里（JPopupMenu 用独立窗口显示），禁用表格并不会
                // 让它失效；只读预览需一并移除，避免「转为变量」等菜单项仍可点击。
                table.setComponentPopupMenu(null);
            } else if (component instanceof AbstractButton) {
                component.setEnabled(false);
            }
        }
    }

    private static List<Component> collect(Component root) {
        List<Component> result = new ArrayList<>();
        walk(root, result);
        return result;
    }

    private static void walk(Component component, List<Component> result) {
        result.add(component);
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                walk(child, result);
            }
        }
    }
}
