package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.dto.LoginDTO;
import com.fitness.fitness.dto.RegisterDTO;
import com.fitness.fitness.dto.UpdatePasswordDTO;
import com.fitness.fitness.entity.User;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.UserMapper;
import com.fitness.fitness.util.JwtUtil;
import com.fitness.fitness.util.UploadFileUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 用户登录、注册与密码修改的业务逻辑测试
 */
@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private JwtUtil jwtUtil;
    @Mock
    private UploadFileUtil fileUtil;
    @InjectMocks
    private UserServiceImpl userService;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder();

    private User userWithPassword(String rawPassword, int status) {
        User user = new User();
        user.setId(1L);
        user.setUsername("tester");
        user.setPassword(encoder.encode(rawPassword));
        user.setStatus(status);
        return user;
    }

    private LoginDTO loginDTO(String password) {
        LoginDTO dto = new LoginDTO();
        dto.setUsername("tester");
        dto.setPassword(password);
        return dto;
    }

    @Test
    void login_success_returnsToken() {
        when(userMapper.selectByUsername("tester")).thenReturn(userWithPassword("123456", 1));
        when(jwtUtil.generateToken(1L)).thenReturn("jwt-token");

        String token = userService.login(loginDTO("123456"));

        assertEquals("jwt-token", token);
        verify(userMapper, never()).updateById(any());
    }

    @Test
    void login_wrongPassword_throws() {
        when(userMapper.selectByUsername("tester")).thenReturn(userWithPassword("123456", 1));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.login(loginDTO("000000")));
        assertEquals("用户名或密码错误", ex.getMessage());
    }

    @Test
    void login_disabledAccount_throws() {
        when(userMapper.selectByUsername("tester")).thenReturn(userWithPassword("123456", 0));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.login(loginDTO("123456")));
        assertEquals("账号已被禁用，请联系管理员", ex.getMessage());
    }

    @Test
    void login_legacyPlainPassword_upgradesToBcrypt() {
        User user = new User();
        user.setId(1L);
        user.setUsername("tester");
        user.setPassword("123456");
        user.setStatus(1);
        when(userMapper.selectByUsername("tester")).thenReturn(user);
        when(jwtUtil.generateToken(1L)).thenReturn("jwt-token");

        userService.login(loginDTO("123456"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        String upgraded = captor.getValue().getPassword();
        assertTrue(upgraded.startsWith("$2"));
        assertTrue(encoder.matches("123456", upgraded));
    }

    @Test
    void register_passwordMismatch_throws() {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername("newuser");
        dto.setPassword("123456");
        dto.setRePassword("123457");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.register(dto));
        assertEquals("两次密码输入不一致", ex.getMessage());
        verifyNoInteractions(userMapper);
    }

    @Test
    void register_duplicateUsername_throws() {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername("newuser");
        dto.setPassword("123456");
        dto.setRePassword("123456");
        when(userMapper.selectByUsername("newuser")).thenReturn(new User());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.register(dto));
        assertEquals("用户名已存在", ex.getMessage());
    }

    @Test
    void register_success_encryptsPasswordAndSetsUserRole() {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername("newuser");
        dto.setPassword("123456");
        dto.setRePassword("123456");
        dto.setNickname("新用户");
        when(userMapper.selectByUsername("newuser")).thenReturn(null);

        userService.register(dto);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User saved = captor.getValue();
        assertEquals("newuser", saved.getUsername());
        assertEquals("USER", saved.getRole());
        assertEquals("新用户", saved.getNickname());
        assertNotNull(saved.getCreateTime());
        assertTrue(encoder.matches("123456", saved.getPassword()));
    }

    @Test
    void updatePassword_oldPasswordWrong_throws() {
        when(userMapper.selectById(1L)).thenReturn(userWithPassword("123456", 1));
        UpdatePasswordDTO dto = new UpdatePasswordDTO();
        dto.setOldPassword("000000");
        dto.setNewPassword("654321");
        dto.setConfirmPassword("654321");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.updatePassword(dto, 1L));
        assertEquals("原密码错误", ex.getMessage());
    }

    @Test
    void updatePassword_success_storesNewHash() {
        User user = userWithPassword("123456", 1);
        when(userMapper.selectById(1L)).thenReturn(user);
        UpdatePasswordDTO dto = new UpdatePasswordDTO();
        dto.setOldPassword("123456");
        dto.setNewPassword("654321");
        dto.setConfirmPassword("654321");

        userService.updatePassword(dto, 1L);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        assertTrue(encoder.matches("654321", captor.getValue().getPassword()));
    }
}
