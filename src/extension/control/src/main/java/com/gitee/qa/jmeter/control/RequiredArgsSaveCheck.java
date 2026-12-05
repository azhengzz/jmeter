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

package com.gitee.qa.jmeter.control;

import java.awt.event.ActionEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.AbstractAction;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.Command;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.util.JMeterUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.auto.service.AutoService;

/**
 * 保存 jmx 前提示「Include 控制器（带参数）」缺失的必传参数。
 *
 * <p>5.1.1 曾在 {@code org.apache.jmeter.gui.action.Save} 中通过反射调用
 * {@link ParameterIncludeController#checkRequiredArgs()} 实现该预检；迁移到 5.6.3 时
 * 因 {@code JMeterTreeModel.recursiveHashTree()} 被移除而丢失。这里改用
 * {@link JMeterTreeModel#getNodesOfType(Class)} 直接查找节点，并通过
 * {@link Command} 扩展点挂到保存动作上，无需修改 core。
 *
 * <p>与 5.1.1 保持一致：只弹窗提示，不阻止保存。
 */
@AutoService(Command.class)
public class RequiredArgsSaveCheck extends AbstractAction {

    private static final Logger log = LoggerFactory.getLogger(RequiredArgsSaveCheck.class);

    private static final Set<String> SAVE_ACTIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            ActionNames.SAVE,
            ActionNames.SAVE_ALL_AS,
            ActionNames.SAVE_AS,
            ActionNames.SAVE_AS_TEST_FRAGMENT)));

    @Override
    public Set<String> getActionNames() {
        return SAVE_ACTIONS;
    }

    @Override
    public void doAction(ActionEvent e) {
        if (!SAVE_ACTIONS.contains(e.getActionCommand())) {
            return;
        }
        GuiPackage guiPackage = GuiPackage.getInstance();
        if (guiPackage == null) { // 非 GUI 模式
            return;
        }
        List<JMeterTreeNode> nodes = guiPackage.getTreeModel()
                .getNodesOfType(ParameterIncludeController.class);
        for (JMeterTreeNode node : nodes) {
            try {
                ((ParameterIncludeController) node.getTestElement()).checkRequiredArgs();
            } catch (IllegalArgumentException ex) {
                JMeterUtils.reportErrorToUser(ex.getMessage(), ex);
            } catch (RuntimeException ex) { // NOSONAR 校验失败不应打断保存
                log.error("Failed to check required args of {}", node.getName(), ex);
            }
        }
    }
}
