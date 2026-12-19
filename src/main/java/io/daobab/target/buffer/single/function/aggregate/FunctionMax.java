package io.daobab.target.buffer.single.function.aggregate;

import io.daobab.model.Column;
import io.daobab.model.RelatedTo;
import io.daobab.statement.function.type.ColumnFunction;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.single.function.AggregateFunction;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

public class FunctionMax extends AggregateFunction {


    @Override
    public String mode() {
        return "MAX";
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Override
    public <F> String applyFunction(Entities entities, ColumnFunction<?, F, ?, ?> columnFunction) {
        Column<?, F, RelatedTo> targetColumn = columnFunction.getFinalColumn();
        List<BigDecimal> fields = (List<BigDecimal>) entities.stream()
                .map(e -> targetColumn.getValueOf((RelatedTo) e))
                .filter(Objects::nonNull)
                .map(c -> new BigDecimal(c.toString()))
                .collect(Collectors.toList());

        //no starting value: starting from 0 made the maximum of negative values 0; without any value it is null
        return fields.stream().reduce(BigDecimal::max).map(String::valueOf).orElse(null);
    }
}
