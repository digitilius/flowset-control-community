package io.flowset.control.service.cmmn;

import io.flowset.control.entity.cmmn.CaseInstanceFilter;
import io.flowset.control.service.ItemListLoadContext;
import io.jmix.core.Sort;

public class CaseInstanceLoadContext extends ItemListLoadContext<CaseInstanceFilter> {

    public CaseInstanceLoadContext setFilter(CaseInstanceFilter filter) {
        this.filter = filter;
        return this;
    }

    public CaseInstanceLoadContext setFirstResult(Integer firstResult) {
        this.firstResult = firstResult;
        return this;
    }

    public CaseInstanceLoadContext setMaxResults(Integer maxResults) {
        this.maxResults = maxResults;
        return this;
    }

    public CaseInstanceLoadContext setSort(Sort sort) {
        this.sort = sort;
        return this;
    }
}