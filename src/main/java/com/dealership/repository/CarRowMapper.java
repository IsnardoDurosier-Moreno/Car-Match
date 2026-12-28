package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;

//import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;

public class CarRowMapper {

    public Car mapRow(ResultSet rs) throws SQLException {
        return new Car(
                rs.getString("public_id"),
                rs.getString("make_name"),
                rs.getString("model_name"),
                rs.getString("trim_name"),
                rs.getInt("year"),
                BodyStyle.valueOf(rs.getString("body_style")),
                rs.getBigDecimal("msrp"),
                rs.getBigDecimal("used_market_value"),
                rs.getInt("horsepower"),
                rs.getInt("mpg_city"),
                rs.getInt("mpg_highway"),
                rs.getObject("reliability_score", Integer.class),   // getInt would turn NULL into 0
                Drivetrain.valueOf(rs.getString("drivetrain")),
                rs.getInt("engine_cylinders"),
                Transmission.valueOf(rs.getString("transmission")),
                rs.getObject("aftermarket_support", Integer.class),   // getInt would turn NULL into 0
                rs.getBoolean("discontinued"),
                rs.getInt("cargo_capacity_lbs"),
                rs.getInt("seating_capacity"));
    }
}
