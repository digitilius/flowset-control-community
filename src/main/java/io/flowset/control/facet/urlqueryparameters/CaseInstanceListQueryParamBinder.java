/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.facet.urlqueryparameters;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.router.QueryParameters;
import io.flowset.control.entity.cmmn.CaseInstanceFilter;
import io.flowset.control.entity.cmmn.CaseInstanceState;
import io.jmix.flowui.component.formlayout.JmixFormLayout;
import io.jmix.flowui.model.InstanceContainer;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static io.flowset.control.view.util.FilterQueryParamUtils.getSingleParam;
import static io.flowset.control.view.util.FilterQueryParamUtils.getStringParam;

public class CaseInstanceListQueryParamBinder extends AbstractFilterUrlQueryParamBinder {

    public static final String CASE_INSTANCE_ID_PARAM = "caseInstanceId";
    public static final String CASE_DEFINITION_KEY_PARAM = "caseDefinitionKey";
    public static final String BUSINESS_KEY_PARAM = "businessKey";
    public static final String INSTANCE_STATE_PARAM = "instanceState";

    protected final InstanceContainer<CaseInstanceFilter> filterDc;
    protected final Runnable loadDelegate;

    public CaseInstanceListQueryParamBinder(InstanceContainer<CaseInstanceFilter> filterDc, Runnable loadDelegate,
                                            JmixFormLayout filterForm) {
        super();
        this.filterDc = filterDc;
        this.loadDelegate = loadDelegate;
        addValueChangeListeners(filterForm);
    }

    @Override
    public Component getComponent() {
        return null;
    }

    @Override
    protected Map<String, List<String>> getEmptyParametersMap() {
        return Map.of(
                CASE_INSTANCE_ID_PARAM, Collections.emptyList(),
                CASE_DEFINITION_KEY_PARAM, Collections.emptyList(),
                BUSINESS_KEY_PARAM, Collections.emptyList(),
                INSTANCE_STATE_PARAM, Collections.emptyList());
    }

    @Override
    public void updateState(QueryParameters queryParameters) {
        CaseInstanceFilter filter = filterDc.getItem();
        filter.setCaseInstanceId(getStringParam(queryParameters, CASE_INSTANCE_ID_PARAM));
        filter.setCaseDefinitionKey(getStringParam(queryParameters, CASE_DEFINITION_KEY_PARAM));
        filter.setBusinessKey(getStringParam(queryParameters, BUSINESS_KEY_PARAM));
        filter.setInstanceState(getSingleParam(queryParameters, INSTANCE_STATE_PARAM, CaseInstanceState::fromId));
        loadDelegate.run();
    }

    protected void addValueChangeListeners(JmixFormLayout filterForm) {
        addComponentValueChangeListener(filterForm.getOwnComponent("caseInstanceIdField"),
                CASE_INSTANCE_ID_PARAM, o -> (String) o);
        addComponentValueChangeListener(filterForm.getOwnComponent("caseDefinitionKeyField"),
                CASE_DEFINITION_KEY_PARAM, o -> (String) o);
        addComponentValueChangeListener(filterForm.getOwnComponent("businessKeyField"),
                BUSINESS_KEY_PARAM, o -> (String) o);
        addComponentValueChangeListener(filterForm.getComponent("instanceStateField"),
                INSTANCE_STATE_PARAM, o -> o != null ? ((CaseInstanceState) o).getId() : null);
    }
}