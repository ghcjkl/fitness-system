package com.fitness.fitness.serviceimpl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.AiPlan;
import com.fitness.fitness.entity.AiPlanAdopt;
import com.fitness.fitness.entity.Diet;
import com.fitness.fitness.entity.HealthRecord;
import com.fitness.fitness.entity.Sport;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.AiPlanAdoptMapper;
import com.fitness.fitness.mapper.AiPlanMapper;
import com.fitness.fitness.mapper.DietMapper;
import com.fitness.fitness.mapper.SportMapper;
import com.fitness.fitness.service.AiPlanService;
import com.fitness.fitness.service.HealthRecordService;
import com.fitness.fitness.util.AiHttpUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AiPlanServiceImpl implements AiPlanService {
    private static final String DIET = "DIET";
    private static final String SPORT = "SPORT";
    // 餐次标题：早餐（约 25%，约 450 kcal）
    private static final Pattern MEAL_HEADER = Pattern.compile(
            "^(早餐|午餐|晚餐|加餐)（约\\s*(\\d+)%，约\\s*([\\d,]+)\\s*kcal）");
    // 运动方案的每日安排：周一  训练内容
    private static final Pattern  DAY_LINE = Pattern.compile("^(周[一二三四五六日])\\s+(.+)$");
    private static final Pattern MINUTES = Pattern.compile("(\\d+)\\s*分钟");
    private static final Pattern KCAL = Pattern.compile("([\\d,]+)\\s*kcal");
    private static final Pattern GRAM = Pattern.compile("([\\d.]+)\\s*(?:g|克|ml|毫升)");
    private static final Pattern PROTEIN = Pattern.compile("蛋白质\\s*(\\d+)\\s*g");
    private static final Pattern FAT = Pattern.compile("脂肪\\s*(\\d+)\\s*g");
    private static final Pattern CARB = Pattern.compile("碳水\\s*(\\d+)\\s*g");

    @Autowired
    private AiPlanMapper aiPlanMapper;
    @Autowired
    private AiPlanAdoptMapper adoptMapper;
    @Autowired
    private DietMapper dietMapper;
    @Autowired
    private SportMapper sportMapper;
    @Autowired
    private AiHttpUtil aiHttpUtil;
    @Autowired
    private HealthRecordService healthRecordService;

    @Override
    public Map<String, Object> generate(String type, String remark, Long userId) {
        String planType = normalize(type);
        HealthRecord record = healthRecordService.getByUserId(userId);
        if (record == null) {
            throw new BusinessException("请先填写健康档案，再生成个性化方案");
        }

        Map<String, Object> param = new HashMap<>();
        param.put("health", record);
        param.put("planType", planType);
        if (remark != null && !remark.isBlank()) {
            param.put("remark", remark);
        }

        String uri = DIET.equals(planType) ? "/rag/plan/diet" : "/rag/plan/sport";
        Map<String, Object> aiResult = aiHttpUtil.postAi(uri, param);
        if (aiResult == null || aiResult.get("answer") == null) {
            throw new BusinessException("AI 服务返回结果异常");
        }

        AiPlan plan = new AiPlan();
        plan.setUserId(userId);
        plan.setPlanType(planType);
        plan.setContent(aiResult.get("answer").toString());
        Object sources = aiResult.get("sources");
        if (sources != null) {
            plan.setSources(JSONUtil.toJsonStr(sources));
        }
        plan.setCreateTime(LocalDateTime.now());
        aiPlanMapper.insert(plan);

        Map<String, Object> result = new HashMap<>(aiResult);
        result.put("planId", plan.getId());
        result.put("planType", planType);
        result.put("createTime", plan.getCreateTime().toString());
        return result;
    }

    @Override
    public AiPlan latest(String type, Long userId) {
        String planType = normalize(type);
        AiPlan plan = aiPlanMapper.selectOne(Wrappers.<AiPlan>lambdaQuery()
                .eq(AiPlan::getUserId, userId)
                .eq(AiPlan::getPlanType, planType)
                .orderByDesc(AiPlan::getCreateTime)
                .last("LIMIT 1"));
        if (plan != null) {
            plan.setAdoptedToday(adoptMapper.selectCount(Wrappers.<AiPlanAdopt>lambdaQuery()
                    .eq(AiPlanAdopt::getPlanId, plan.getId())
                    .eq(AiPlanAdopt::getRecordDate, LocalDate.now())) > 0);
        }
        return plan;
    }

    @Override
    public Page<AiPlan> history(String type, Long pageNum, Long pageSize, Long userId) {
        String planType = normalize(type);
        Page<AiPlan> page = new Page<>(pageNum, pageSize);
        return aiPlanMapper.selectPage(page, Wrappers.<AiPlan>lambdaQuery()
                .eq(AiPlan::getUserId, userId)
                .eq(AiPlan::getPlanType, planType)
                .orderByDesc(AiPlan::getCreateTime));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> adopt(Long id, Long userId) {
        AiPlan plan = aiPlanMapper.selectById(id);
        if (plan == null || !plan.getUserId().equals(userId)) {
            throw new BusinessException("方案不存在或无权操作");
        }
        LocalDate today = LocalDate.now();
        // 同一方案同一天只能采纳一次
        boolean adopted = adoptMapper.selectCount(Wrappers.<AiPlanAdopt>lambdaQuery()
                .eq(AiPlanAdopt::getPlanId, id)
                .eq(AiPlanAdopt::getRecordDate, today)) > 0;
        if (adopted) {
            throw new BusinessException("该方案今天已采纳，请勿重复添加");
        }

        Map<String, Object> result = DIET.equals(plan.getPlanType())
                ? adoptDiet(plan, userId) : adoptSport(plan, userId);
        result.put("planType", plan.getPlanType());

        // 休息日没有写入记录，不需要占用当天的采纳标记
        if (result.get("added") instanceof Number number && number.intValue() > 0) {
            AiPlanAdopt mark = new AiPlanAdopt();
            mark.setPlanId(id);
            mark.setUserId(userId);
            mark.setRecordDate(today);
            mark.setCreateTime(LocalDateTime.now());
            try {
                adoptMapper.insert(mark);
            } catch (DuplicateKeyException e) {
                // 并发重复提交：回滚已写入的记录
                throw new BusinessException("该方案今天已采纳，请勿重复添加");
            }
        }
        return result;
    }

    //饮食方案：每个餐次生成一条今日饮食记录，宏量营养素按餐次占比拆分。
    private Map<String, Object> adoptDiet(AiPlan plan, Long userId) {
        String[] lines = plan.getContent().split("\\R");
        int kcalTarget = 0, proteinTarget = 0, fatTarget = 0, carbTarget = 0;
        for (String line : lines) {
            String text = line.trim();
            if (!text.startsWith("每日目标：")) continue;
            kcalTarget = firstInt(text, KCAL);
            proteinTarget = firstInt(text, PROTEIN);
            fatTarget = firstInt(text, FAT);
            carbTarget = firstInt(text, CARB);
            break;
        }

        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now();
        List<Diet> records = new ArrayList<>();
        String meal = null;
        int pct = 0;
        double kcal = 0;
        List<String> items = new ArrayList<>();
        for (String line : lines) {
            String text = line.trim();
            Matcher header = MEAL_HEADER.matcher(text);
            if (header.find()) {
                addDietRecord(records, userId, meal, pct, kcal, items,
                        proteinTarget, fatTarget, carbTarget, today, now);
                meal = header.group(1);
                // 营养占比限定在 0-100，防止方案文本里的异常数值放大营养目标
                pct = Math.min(Math.max(Integer.parseInt(header.group(2)), 0), 100);
                kcal = Double.parseDouble(header.group(3).replace(",", ""));
                items = new ArrayList<>();
                continue;
            }
            // 进入执行要点等板块后不再把列表项算进餐次
            if (text.startsWith("执行要点") || text.startsWith("针对你的忌口")
                    || text.startsWith("需要特别注意")) {
                addDietRecord(records, userId, meal, pct, kcal, items,
                        proteinTarget, fatTarget, carbTarget, today, now);
                meal = null;
                items = new ArrayList<>();
                continue;
            }
            if (meal != null && text.startsWith("- ")) {
                for (String part : text.substring(2).split("\\s*\\+\\s*")) {
                    if (!part.isBlank()) items.add(part.trim());
                }
            }
        }
        addDietRecord(records, userId, meal, pct, kcal, items,
                proteinTarget, fatTarget, carbTarget, today, now);

        if (records.isEmpty()) {
            throw new BusinessException("方案中没有可采纳的餐次内容");
        }
        records.forEach(dietMapper::insert);
        Map<String, Object> result = new HashMap<>();
        result.put("added", records.size());
        result.put("message", "已添加 " + records.size() + " 条今日饮食记录"
                + (kcalTarget > 0 ? "，目标 " + kcalTarget + " kcal" : ""));
        return result;
    }

    //运动方案：只取今天对应星期的那一条安排。
    private Map<String, Object> adoptSport(AiPlan plan, Long userId) {
        LocalDate today = LocalDate.now();
        String weekDay = chineseWeekday(today);
        String activity = null;
        for (String line : plan.getContent().split("\\R")) {
            Matcher day = DAY_LINE.matcher(line.trim());
            if (day.matches() && weekDay.equals(day.group(1))) {
                activity = day.group(2).trim();
                break;
            }
        }
        if (activity == null || activity.isBlank()) {
            throw new BusinessException("方案中没有找到" + weekDay + "的训练安排");
        }

        Map<String, Object> result = new HashMap<>();
        Matcher minutes = MINUTES.matcher(activity);
        if (!minutes.find()) {
            result.put("added", 0);
            result.put("message", weekDay + "是休息日：" + activity + "，无需添加记录");
            return result;
        }
        Matcher kcal = KCAL.matcher(activity);
        Sport sport = new Sport();
        sport.setUserId(userId);
        sport.setSportType(resolveSportType(activity));
        sport.setExerciseName(cut(activity, 100));
        sport.setDuration(Integer.parseInt(minutes.group(1)));
        sport.setConsumeCalorie(kcal.find()
                ? Double.parseDouble(kcal.group(1).replace(",", "")) : null);
        sport.setRemark("来自 AI 方案");
        sport.setRecordDate(today);
        sport.setCreateTime(LocalDateTime.now());
        sportMapper.insert(sport);

        result.put("added", 1);
        result.put("message", "已添加今日运动记录：" + cut(activity, 40));
        return result;
    }

    private void addDietRecord(List<Diet> records, Long userId, String meal, int pct, double kcal,
                               List<String> items, int proteinTarget, int fatTarget, int carbTarget,
                               LocalDate date, LocalDateTime now) {
        if (meal == null || items.isEmpty()) return;
        Diet diet = new Diet();
        diet.setUserId(userId);
        diet.setMealType(meal);
        diet.setFoodName(cut(String.join("、", items), 100));
        diet.setIntake(sumGrams(String.join(" ", items)));
        diet.setCalorie(kcal);
        diet.setProtein(proteinTarget > 0 ? round1(proteinTarget * pct / 100.0) : null);
        diet.setFat(fatTarget > 0 ? round1(fatTarget * pct / 100.0) : null);
        diet.setCarb(carbTarget > 0 ? round1(carbTarget * pct / 100.0) : null);
        diet.setRecordDate(date);
        diet.setCreateTime(now);
        records.add(diet);
    }

    private String resolveSportType(String activity) {
        if (activity.contains("间歇")) return "间歇训练";
        if (activity.contains("力量")) return "力量训练";
        if (activity.contains("有氧")) return "有氧";
        if (activity.contains("太极") || activity.contains("八段锦")) return "养生";
        if (activity.contains("恢复") || activity.contains("拉伸") || activity.contains("休息")) return "拉伸恢复";
        return "运动";
    }

    private String chineseWeekday(LocalDate date) {
        String[] names = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        return names[date.getDayOfWeek().getValue() - 1];
    }

    private int firstInt(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? Integer.parseInt(matcher.group(1).replace(",", "")) : 0;
    }

    //粗略统计食材克数，ml 按 1:1 视为克。
    private double sumGrams(String text) {
        Matcher matcher = GRAM.matcher(text);
        double total = 0;
        while (matcher.find()) {
            try {
                total += Double.parseDouble(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // 跳过无法解析的数值
            }
        }
        return round1(total);
    }

    private double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private String cut(String text, int max) {
        // 边界保护：非正数上限直接返回空串，避免 substring(0, -1) 越界
        if (text == null || max <= 0) return "";
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    private String normalize(String type) {
        if (type == null || type.isBlank()) {
            throw new BusinessException("方案类型不能为空");
        }
        String planType = type.trim().toUpperCase();
        if (!DIET.equals(planType) && !SPORT.equals(planType)) {
            throw new BusinessException("方案类型只支持 diet 或 sport");
        }
        return planType;
    }
}
