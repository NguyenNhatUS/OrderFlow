# Lộ Trình Thực Chiến Học Deploy & CI/CD Từ Con Số 0 (Kèm Lab Xuyên Suốt: OrderFlow API)

Tài liệu này được thiết kế dành riêng cho người **chưa có nhiều kinh nghiệm về Deploy và CI/CD**, đi theo đúng thứ tự thực chiến hiệu quả nhất: **hiểu bản chất → tự tay làm được bằng tay → rồi mới tự động hóa bằng GitHub Actions**.

> **Nguyên tắc vàng:** *Hãy tự tay Deploy thủ công thành công ít nhất 1 lần trước khi viết CI/CD.*
> Bởi vì CI/CD thực chất chỉ là việc viết kịch bản để máy chạy tự động đúng những bước mà bạn đã hiểu và từng tự tay kiểm soát.

---

## Bản Đồ Lộ Trình Tổng Quan

Lộ trình gồm **5 chặng liên hoàn**, dừng ở mức **tự động hóa hoàn chỉnh bằng GitHub Actions (CI + CD + Smoke Test + Auto-Rollback)**:

```mermaid
flowchart LR
    P0["Phần 0: Khởi tạo Lab OrderFlow API"] --> P1["Phần 1: Linux, SSH, DNS & Networking"]
    P1 --> P2["Phần 2: Docker, Compose & GHCR"]
    P2 --> P3["Phần 3: Deploy Thủ Công (VPS + HTTPS)"]
    P3 --> P4["Phần 4: CI/CD với GitHub Actions"]
```

- **Lab xuyên suốt:** Backend **Quản lý Đơn hàng (`OrderFlow API`)** — nghiệp vụ cực gọn (chỉ 1 entity `Order`, 3 API chính + 1 API healthcheck) để bạn dồn **90% thời gian** vào học Linux, Docker, Reverse Proxy, HTTPS và GitHub Actions.

---

## Phần 0: Khởi Tạo Lab Xuyên Suốt — `OrderFlow API` (Backend Quản Lý Đơn Hàng)

### Mục tiêu của Phần 0
Tạo một repo GitHub hoàn toàn độc lập (`orderflow-api`) có:
- Java 21 + Spring Boot 3.4 + Spring Data JPA + Spring Boot Actuator + PostgreSQL 16.
- Cấu hình tách biệt khỏi code (12-Factor App).
- Tối thiểu 1 unit test chạy được mà không cần DB thật để sau này phục vụ bài tập **CI chặn PR lỗi**.

> **Vì sao Lab này dùng PostgreSQL (`postgres:16-alpine`)?**
> `postgres:16-alpine` tốn rất ít RAM (phù hợp VPS cấu hình nhỏ 1–2 GB RAM khi bạn thực hành ở Phần 3–4), khởi động chỉ mất vài giây.

### Cấu trúc thư mục repo `orderflow-api`

```text
orderflow-api/
├── .github/
│   └── workflows/               # (Sẽ tạo ở Phần 4: ci.yml, cd.yml)
├── src/
│   ├── main/
│   │   ├── java/com/orderflow/
│   │   │   ├── OrderFlowApplication.java
│   │   │   ├── entity/
│   │   │   │   ├── Order.java
│   │   │   │   └── OrderStatus.java
│   │   │   ├── repository/
│   │   │   │   └── OrderRepository.java
│   │   │   ├── service/
│   │   │   │   └── OrderService.java
│   │   │   └── controller/
│   │   │       └── OrderController.java
│   │   └── resources/
│   │       └── application.yml
│   └── test/
│       ├── java/com/orderflow/
│       │   └── OrderServiceTest.java
│       └── resources/
│           └── application-test.yml
├── .dockerignore                # (Sẽ tạo ở Phần 2)
├── .env.example
├── .gitattributes
├── .gitignore
├── Dockerfile                   # (Sẽ tạo ở Phần 2)
├── docker-compose.yml           # (Sẽ tạo ở Phần 2 - local)
├── docker-compose.prod.yml      # (Sẽ tạo ở Phần 3 - production)
├── mvnw
├── mvnw.cmd
└── pom.xml
```

### Danh sách API của Lab
| Method | Đường dẫn | Ý nghĩa | Dùng để làm gì trong lộ trình |
| --- | --- | --- | --- |
| `GET` | `/actuator/health` | Trả về `{"status":"UP"}` | Docker, Caddy/Nginx và CI/CD dùng để kiểm tra app sống hay chết |
| `POST` | `/api/orders` | Tạo đơn hàng mới | Kiểm tra app ghi được dữ liệu vào PostgreSQL thật |
| `GET` | `/api/orders` | Lấy danh sách đơn hàng | Kiểm tra dữ liệu còn sống sau khi restart container (Volume) |
| `PATCH` | `/api/orders/{id}/status?status=CONFIRMED` | Cập nhật trạng thái đơn (`PENDING`, `CONFIRMED`, `SHIPPED`, `CANCELLED`) | Test cập nhật logic & chạy flow CI/CD |

### Bước 0.1: Tạo project từ Spring Initializr
Truy cập [start.spring.io](https://start.spring.io) và chọn:
- **Project:** Maven | **Language:** Java | **Spring Boot:** `3.4.x` (bản ổn định mới nhất)
- **Group:** `com.orderflow` | **Artifact:** `orderflow-api` | **Java:** `21`
- **Dependencies:** `Spring Web`, `Spring Data JPA`, `PostgreSQL Driver`, `Spring Boot Actuator`, `Validation` (thêm `H2 Database` vào `pom.xml` với `<scope>test</scope>` để test chạy nhanh không cần Postgres).

### Bước 0.2: Cấu hình chuẩn 12-Factor (`src/main/resources/application.yml` & `.env.example`)
Nguyên tắc quan trọng khi học Deploy: **không bao giờ ghi cứng mật khẩu DB hay cấu hình riêng của máy bạn vào code**, hãy đọc qua biến môi trường (`${TEN_BIEN:gia_tri_mac_dinh}`).

File `src/main/resources/application.yml`:

```yaml
spring:
  application:
    name: orderflow-api
  datasource:
    # Ở local hoặc Docker sẽ truyền biến DB_URL, DB_USERNAME, DB_PASSWORD từ ngoài vào
    url: ${DB_URL:jdbc:postgresql://localhost:5432/orderflow}
    username: ${DB_USERNAME:orderflow}
    password: ${DB_PASSWORD:orderflow_secret}
  jpa:
    hibernate:
      ddl-auto: ${JPA_DDL_AUTO:update}
    show-sql: ${JPA_SHOW_SQL:false}

server:
  port: ${PORT:8080}
  # Graceful shutdown: khi container nhận lệnh dừng để deploy bản mới,
  # app sẽ đợi xử lý nốt các request đang chạy (tối đa 30s) rồi mới tắt.
  shutdown: graceful

spring.lifecycle:
  timeout-per-shutdown-phase: 30s

management:
  endpoint:
    health:
      # Bật probes liveness & readiness chuẩn cho container/cloud
      probes:
        enabled: true
  endpoints:
    web:
      exposure:
        # Chỉ mở health công khai, không mở bừa bãi env/beans/shutdown
        include: health
```

File `.env.example` (commit file này lên Git làm mẫu cho người khác/cho chính bạn trên server, **tuyệt đối không commit file `.env` chứa mật khẩu thật**):

```properties
DB_URL=jdbc:postgresql://db:5432/orderflow
DB_USERNAME=orderflow
DB_PASSWORD=change_me_strong_password
JPA_DDL_AUTO=update
JPA_SHOW_SQL=false
```

File `.gitignore` (đảm bảo chứa các dòng sau):

```gitignore
target/
.env
*.log
.idea/
.vscode/
```

### Bước 0.3: Code tối giản cho Lab

`src/main/java/com/orderflow/entity/OrderStatus.java`:

```java
package com.orderflow.entity;

public enum OrderStatus {
    PENDING, CONFIRMED, SHIPPED, CANCELLED
}
```

`src/main/java/com/orderflow/entity/Order.java`:

```java
package com.orderflow.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "orders")
public class Order {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String customerName;

    @Column(nullable = false)
    private String productName;

    @Column(nullable = false)
    private Integer quantity;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal totalPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status = OrderStatus.PENDING;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Order() {}

    public Order(String customerName, String productName, Integer quantity, BigDecimal totalPrice) {
        this.customerName = customerName;
        this.productName = productName;
        this.quantity = quantity;
        this.totalPrice = totalPrice;
    }

    // Getter & Setter
    public Long getId() { return id; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
    public BigDecimal getTotalPrice() { return totalPrice; }
    public void setTotalPrice(BigDecimal totalPrice) { this.totalPrice = totalPrice; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
}
```

`src/main/java/com/orderflow/repository/OrderRepository.java`:

```java
package com.orderflow.repository;

import com.orderflow.entity.Order;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<Order, Long> {
}
```

`src/main/java/com/orderflow/service/OrderService.java`:

```java
package com.orderflow.service;

import com.orderflow.entity.Order;
import com.orderflow.entity.OrderStatus;
import com.orderflow.repository.OrderRepository;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.List;

@Service
public class OrderService {
    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public Order createOrder(String customerName, String productName, Integer quantity, BigDecimal unitPrice) {
        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than 0");
        }
        BigDecimal total = unitPrice.multiply(BigDecimal.valueOf(quantity));
        return orderRepository.save(new Order(customerName, productName, quantity, total));
    }

    public List<Order> getAllOrders() {
        return orderRepository.findAll();
    }

    public Order updateStatus(Long id, OrderStatus newStatus) {
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + id));
        order.setStatus(newStatus);
        return orderRepository.save(order);
    }
}
```

`src/main/java/com/orderflow/controller/OrderController.java`:

```java
package com.orderflow.controller;

import com.orderflow.entity.Order;
import com.orderflow.entity.OrderStatus;
import com.orderflow.service.OrderService;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    public record CreateOrderRequest(
            @NotBlank String customerName,
            @NotBlank String productName,
            @NotNull @Min(1) Integer quantity,
            @NotNull @DecimalMin("0.01") BigDecimal unitPrice
    ) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Order create(@RequestBody @jakarta.validation.Valid CreateOrderRequest req) {
        return orderService.createOrder(req.customerName(), req.productName(), req.quantity(), req.unitPrice());
    }

    @GetMapping
    public List<Order> list() {
        return orderService.getAllOrders();
    }

    @PatchMapping("/{id}/status")
    public Order updateStatus(@PathVariable Long id, @RequestParam OrderStatus status) {
        return orderService.updateStatus(id, status);
    }
}
```

### Bước 0.4: Tạo Test để phục vụ CI ở Phần 4
`src/test/resources/application-test.yml` (dùng H2 in-memory để chạy test trên CI không cần Postgres):

```yaml
spring:
  datasource:
    url: jdbc:h2:mem:orderflow_test;DB_CLOSE_DELAY=-1
    driver-class-name: org.h2.Driver
    username: sa
    password:
  jpa:
    hibernate:
      ddl-auto: create-drop
```

`src/test/java/com/orderflow/OrderServiceTest.java`:

```java
package com.orderflow;

import com.orderflow.entity.Order;
import com.orderflow.entity.OrderStatus;
import com.orderflow.repository.OrderRepository;
import com.orderflow.service.OrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @InjectMocks
    private OrderService orderService;

    @Test
    void createOrder_calculatesTotalAndSetsPendingStatus() {
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.createOrder("Nguyen Van A", "Laptop", 2, new BigDecimal("1500.00"));

        assertThat(result.getTotalPrice()).isEqualByComparingTo("3000.00");
        assertThat(result.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void createOrder_rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> orderService.createOrder("A", "Mouse", 0, new BigDecimal("10.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
```

### Bước 0.5: Đẩy lên GitHub và tránh lỗi kinh điển trên Windows
> **Cảnh báo cực kỳ quan trọng cho người dùng Windows:**
> GitHub Actions và Docker container đều chạy **Linux**. Trên Windows, file `mvnw` (Maven Wrapper cho Linux) rất hay bị 2 lỗi:
> 1. Thiếu quyền thực thi (`Permission denied: ./mvnw`).
> 2. Dính ký tự xuống dòng CRLF (`\r\n`) của Windows gây lỗi `./mvnw: not found` hoặc `\r: command not found`.

Hãy tạo file `.gitattributes` ngay ở thư mục gốc repo:

```text
* text=auto eol=lf
*.cmd text eol=crlf
mvnw text eol=lf
```

Sau đó chạy các lệnh sau để đẩy lên GitHub:

```powershell
git init -b main
git add .
# Cấp quyền thực thi (+x) cho file mvnw ngay trong index của Git
git update-index --chmod=+x mvnw
git commit -m "chore: init orderflow-api lab"
# Tạo repo trống 'orderflow-api' trên GitHub rồi gán remote:
git remote add origin https://github.com/<USERNAME_CUA_BAN>/orderflow-api.git
git push -u origin main
```

**Checkpoint Phần 0:**
- Chạy `.\mvnw.cmd test` trên máy báo `BUILD SUCCESS`.
- Code đã nằm trên nhánh `main` của GitHub, có `.env.example`, không có `.env`.

---

## Phần 1: Nền Tảng Linux, SSH, Networking & DNS/HTTPS

### A. Kiến thức cốt lõi cho người mới

#### 1. Linux & Terminal thực chiến (chỉ học thứ dùng khi Deploy)
Gần 95% server chạy backend ngoài thực tế là **Linux** (Ubuntu Server là phổ biến nhất cho người mới). Bạn không cần thuộc cả trăm lệnh, chỉ cần nắm 5 nhóm sau:

- **Thư mục hay dùng khi deploy:**
  - `~` (ví dụ `/home/deploy`): thư mục cá nhân của user đang đăng nhập.
  - `/opt/orderflow`: nơi thường dùng để đặt file cấu hình dự án (`docker-compose.prod.yml`, `.env`).
  - `/etc`: nơi chứa file cấu hình hệ thống (ví dụ `/etc/ssh/sshd_config`, `/etc/caddy/Caddyfile`).
  - `/var/log`: nơi chứa log hệ thống.
- **Quyền file (`chmod`, `chown`, `sudo`):**
  - Mỗi file có 3 nhóm quyền: `User (chủ) | Group | Others`, mỗi nhóm gồm `r` (đọc = 4), `w` (ghi = 2), `x` (thực thi = 1).
  - Ví dụ: `chmod 600 ~/.ssh/id_ed25519` nghĩa là **chỉ chủ sở hữu được đọc/ghi**, người khác không được phép đụng vào (SSH bắt buộc private key phải để `600`, nếu không sẽ từ chối chạy).
  - `sudo`: chạy lệnh với quyền quản trị tối cao (`root`) — chỉ dùng khi cài phần mềm hoặc sửa file trong `/etc`.
- **Quản lý tiến trình & dịch vụ (`systemd`):**
  - `systemctl status caddy` / `systemctl restart docker`: xem trạng thái hoặc khởi động lại một dịch vụ nền.
  - `journalctl -u caddy -f`: xem log trực tiếp của dịch vụ `caddy`.
- **Kiểm tra mạng & log:**
  - `ss -tulpn`: xem **những port nào đang mở** trên server và tiến trình nào đang chiếm port đó (lệnh cực kỳ quan trọng để kiểm tra xem Database có bị lộ ra ngoài Internet hay không!).
  - `tail -f app.log` / `grep -i "error" app.log`: theo dõi log theo thời gian thực và lọc lỗi.

#### 2. Networking & Web cơ bản (Hiểu luồng đi của 1 Request)
Hãy hình dung hành trình khi người dùng gõ URL API vào trình duyệt hoặc Postman:

```mermaid
flowchart LR
    Client["Client / Postman (HTTPS :443)"] -->|"1. Hỏi DNS lấy IP"| DNS["DNS (domain -> VPS_IP)"]
    Client -->|"2. Gửi request tới IP:443"| UFW["Firewall UFW (Chỉ mở 22, 80, 443)"]
    UFW --> Proxy["Reverse Proxy: Caddy / Nginx (:80, :443)"]
    Proxy -->|"3. Giải mã SSL, chuyển tiếp nội bộ"| App["OrderFlow App (127.0.0.1:8080)"]
    App -->|"4. Mạng Docker nội bộ"| DB["PostgreSQL (db:5432)"]
```

- **IP Public vs `127.0.0.1` vs `0.0.0.0`:**
  - **IP Public** (ví dụ `103.x.x.x`): địa chỉ của VPS ngoài Internet.
  - **`127.0.0.1` (`localhost`)**: địa chỉ *chỉ nội bộ bên trong chính máy đó* mới gọi được; người ngoài Internet **không bao giờ** gọi thẳng vào `127.0.0.1` của VPS được.
  - **`0.0.0.0`**: lắng nghe trên **mọi** card mạng (bao gồm cả IP Public). *Vì vậy nếu bạn mở port Postgres `5432` ở `0.0.0.0:5432`, cả thế giới sẽ quét thấy database của bạn!*
- **Port là gì?** Nếu IP là địa chỉ tòa nhà thì **Port** là số phòng:
  - `22`: SSH (điều khiển server từ xa)
  - `80`: HTTP (web thường, không mã hóa)
  - `443`: HTTPS (web có mã hóa SSL/TLS)
  - `8080`: Port mặc định của Spring Boot
  - `5432`: Port mặc định của PostgreSQL
- **DNS (Domain Name System):** dịch tên miền dễ nhớ (`api.myshop.com`) thành IP của VPS thông qua **bản ghi `A`** (`A record`).
  - *Mẹo học miễn phí không cần mua tên miền:* Dùng dịch vụ **sslip.io**. Ví dụ IP VPS của bạn là `34.120.10.5`, thì tên miền `34-120-10-5.sslip.io` tự động trỏ thẳng về `34.120.10.5` và xin được SSL Let's Encrypt thật luôn!
- **Reverse Proxy là gì & Tại sao cần?**
  - Bạn không nên cho Spring Boot nhận trực tiếp traffic từ Internet ở port `8080` hoặc tự quản lý chứng chỉ SSL.
  - Thay vào đó, ta đặt **Reverse Proxy** (Caddy hoặc Nginx) đứng ở cửa trước (port `80` và `443`) để: (1) tự động xử lý **HTTPS/SSL**, (2) che giấu app chạy ở `127.0.0.1:8080`, (3) sau này dễ thêm nén gzip, giới hạn kích thước upload, hoặc cân bằng tải nhiều instance.
- **Firewall (UFW):** giống bảo vệ gác cổng của server — khóa toàn bộ các cửa, chỉ mở đúng cửa `22` (SSH), `80` (HTTP), `443` (HTTPS).

#### 3. SSH Key Authentication (Không dùng mật khẩu để đăng nhập server)
- Khi tạo cặp khóa SSH (`ed25519`), bạn có 2 file:
  - **Public Key (`id_ed25519.pub`)**: giống **ổ khóa** — bạn đem gắn lên VPS (lưu trong `~/.ssh/authorized_keys`). Chia sẻ công khai không sao.
  - **Private Key (`id_ed25519`)**: giống **chìa khóa** — giữ tuyệt mật trên máy cá nhân (và sau này nạp vào GitHub Secrets để CD đăng nhập VPS).

---

### B. Thực hành trên Lab `OrderFlow`

> **Chuẩn bị hạ tầng:** Để thực hành trọn vẹn Phần 1, 3 và 4, bạn nên có 1 VPS Ubuntu 22.04/24.04 (tối thiểu 1 vCPU, 1–2 GB RAM). Các lựa chọn phổ biến: **Oracle Cloud Free Tier** (miễn phí lâu dài), **AWS EC2 / GCP Free Tier**, hoặc thuê VPS giá rẻ (~4–6$/tháng) tại **DigitalOcean / Vultr / Hetzner**. *(Nếu hiện tại chưa có VPS, bạn vẫn có thể làm trước Phần 2 trên máy cá nhân có Docker Desktop).*

#### Bước 1.1: Tạo SSH Key trên máy Windows của bạn (PowerShell)

```powershell
# Tạo cặp khóa Ed25519 hiện đại, an toàn và ngắn gọn
ssh-keygen -t ed25519 -C "orderflow-personal"
# Nhấn Enter để lưu mặc định tại C:\Users\<TEN_BAN>\.ssh\id_ed25519
# Có thể đặt passphrase hoặc nhấn Enter bỏ qua khi mới tập
```

Xem nội dung **Public Key** (lát copy lên VPS):

```powershell
Get-Content $env:USERPROFILE\.ssh\id_ed25519.pub
```

#### Bước 1.2: Đăng nhập VPS lần đầu và tạo user `deploy`
Không nên dùng tài khoản `root` để thao tác hàng ngày hay chạy deploy vì chỉ cần gõ nhầm 1 lệnh là hỏng cả hệ thống.

```bash
# 1. Đăng nhập từ máy bạn bằng user root (hoặc user mặc định nhà cung cấp cấp)
ssh root@<VPS_IP>

# 2. Cập nhật các gói bảo mật trên Ubuntu
apt update && apt upgrade -y

# 3. Tạo user 'deploy' và cấp quyền sudo
adduser deploy
usermod -aG sudo deploy

# 4. Copy SSH public key sang cho user 'deploy'
mkdir -p /home/deploy/.ssh
chmod 700 /home/deploy/.ssh
# Dán nội dung file id_ed25519.pub từ máy bạn vào file sau:
nano /home/deploy/.ssh/authorized_keys
chmod 600 /home/deploy/.ssh/authorized_keys
chown -R deploy:deploy /home/deploy/.ssh
```

#### Bước 1.3: Khóa đăng nhập bằng mật khẩu (Chống tấn công dò pass)
> **Cảnh báo sống còn:** Trước khi tắt đăng nhập mật khẩu, hãy mở **một cửa sổ PowerShell mới** và chạy `ssh deploy@<VPS_IP>` để chắc chắn bạn đăng nhập được bằng SSH key! **Không đóng cửa sổ `root` cũ cho tới khi cửa sổ mới vào thành công.**

Trên VPS (bằng quyền `sudo` của `deploy` hoặc `root`):

```bash
sudo nano /etc/ssh/sshd_config
```

Tìm và sửa (hoặc thêm) 2 dòng sau:

```text
PermitRootLogin no
PasswordAuthentication no
```

Khởi động lại dịch vụ SSH:

```bash
sudo systemctl restart ssh
```

*(Lưu ý: trên một số bản Ubuntu 24.04 dùng socket activation, có thể kiểm tra bằng `sudo systemctl status ssh`.)*

#### Bước 1.4: Bật Firewall UFW

```bash
# Mặc định chặn mọi kết nối đi vào, cho phép đi ra
sudo ufw default deny incoming
sudo ufw default allow outgoing

# QUAN TRỌNG: Luôn mở SSH trước khi bật UFW, nếu không bạn sẽ tự khóa chính mình!
sudo ufw allow OpenSSH
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp

# Bật tường lửa
sudo ufw enable

# Kiểm tra lại các rule đang bật
sudo ufw status verbose
```

> **Lưu ý nếu dùng AWS EC2 / Oracle Cloud / GCP:** Ngoài UFW bên trong Ubuntu, các hãng Cloud còn có **Security Group / Firewall Rule** ở ngoài giao diện Web Console. Bạn cũng phải mở cổng `22`, `80`, `443` ở đó (và **không mở** `5432` hay `8080`).

#### Bước 1.5: Chuẩn bị tên miền (DNS)
- **Nếu có tên miền riêng:** Tạo bản ghi `A` tên `api` (hoặc `@`) trỏ về `<VPS_IP>`.
- **Nếu chưa có tên miền:** Dùng ngay `<VPS_IP_THAY_DAU_CHAM_BANG_GACH_NGANG>.sslip.io`. Ví dụ IP là `34.120.10.5` → domain của bạn là `34-120-10-5.sslip.io`.
- Kiểm tra trên máy Windows bằng PowerShell: `nslookup 34-120-10-5.sslip.io` — phải trả về đúng IP của VPS.

---

### C. Checkpoint & Lỗi thường gặp (Phần 1)

**Checkpoint:**
- [ ] Bạn đăng nhập được VPS bằng `ssh deploy@<VPS_IP>` **không cần nhập mật khẩu VPS**.
- [ ] Thử `ssh root@<VPS_IP>` bị từ chối (`Permission denied`).
- [ ] `sudo ufw status` chỉ hiện `22`, `80`, `443`.
- [ ] `nslookup <DOMAIN_CUA_BAN>` trả về đúng IP của VPS.

| Lỗi thường gặp | Nguyên nhân | Cách sửa |
| --- | --- | --- |
| `Permission denied (publickey)` | Public key dán vào `~/.ssh/authorized_keys` bị xuống dòng/thiếu ký tự, hoặc sai quyền `chmod` | Đảm bảo `~/.ssh` là `700`, `authorized_keys` là `600`, đúng `chown deploy:deploy` |
| Bật UFW xong mất kết nối SSH luôn | Quên chạy `ufw allow OpenSSH` trước `ufw enable` | Vào Web Console (VNC/Serial Console) của nhà cung cấp VPS để chạy `sudo ufw allow OpenSSH` |
| Không SSH vào được sau khi thuê Cloud VPS | Security Group trên Web Console của AWS/Oracle chưa mở port 22 | Mở inbound TCP port `22`, `80`, `443` trên Cloud Console |

---

## Phần 2: Docker, Docker Compose & Container Registry

### A. Kiến thức cốt lõi cho người mới

1. **Docker giải quyết nỗi đau gì?**
   *"Trên máy em chạy bình thường mà lên server lại lỗi!"* — Do khác phiên bản Java, thiếu biến môi trường, khác hệ điều hành. Docker đóng gói toàn bộ **code + Java runtime + thư viện** thành một gói chuẩn hóa gọi là **Container Image**, đảm bảo chạy giống hệt nhau ở mọi nơi.
2. **Phân biệt 3 khái niệm:**
   - **`Dockerfile`**: Bản thiết kế (công thức nấu ăn).
   - **`Image`**: Món ăn đã đóng hộp sẵn (bất biến — không tự sửa khi đang chạy).
   - **`Container`**: Một phiên bản đang chạy từ Image đó. Xóa container không làm mất Image.
3. **3 kỹ thuật viết `Dockerfile` chuẩn Production:**
   - **Layer Caching:** Docker build từng dòng từ trên xuống dưới và cache lại. Nếu bạn `COPY pom.xml` rồi tải thư viện *trước* khi `COPY src`, thì lần sau chỉ sửa code Java, Docker sẽ dùng lại toàn bộ cache thư viện → build nhanh gấp 5–10 lần!
   - **Multi-stage Build:** Giai đoạn 1 (`builder`) dùng `JDK` + Maven để biên dịch ra file `.jar` (nặng ~500MB). Giai đoạn 2 (`runtime`) chỉ copy mỗi file `.jar` sang image `JRE` gọn nhẹ (nặng ~200MB) — vừa nhẹ để kéo nhanh về VPS, vừa không chứa trình biên dịch hay source code trên server.
   - **Non-root User & `HEALTHCHECK`:** Không chạy app bằng quyền `root` bên trong container (giảm rủi ro bảo mật nếu bị tấn công); khai báo `HEALTHCHECK` để Docker biết app thật sự khỏe (HTTP 200 ở `/actuator/health`) chứ không chỉ "tiến trình Java chưa crash".
4. **Volume & Docker Network:**
   - **Volume (`pg_data`):** Dữ liệu bên trong container sẽ **bốc hơi** khi container bị xóa/tạo lại lúc deploy bản mới. Gắn Volume cho PostgreSQL giúp dữ liệu đơn hàng sống sót qua mọi lần nâng cấp app.
   - **Docker Network:** Trong cùng 1 file `docker-compose.yml`, các container nói chuyện với nhau bằng **tên service** (ví dụ `jdbc:postgresql://db:5432/orderflow`). **Tuyệt đối không dùng `localhost`** trong app container để gọi sang DB container (vì `localhost` bên trong container chính là bản thân container app!).
5. **Container Registry & Chiến lược gắn Tag Image:**
   - **Registry** là kho lưu trữ Image (giống GitHub lưu source code). Ta sẽ dùng **GHCR (GitHub Container Registry)** vì miễn phí, gắn liền với tài khoản GitHub và dùng chung `GITHUB_TOKEN` trong GitHub Actions rất tiện.
   - **Đừng chỉ dùng `:latest`!** Nếu mọi lần deploy bạn đều đè lên tag `:latest`, khi bản mới bị sập, bạn **không biết đường nào quay lại bản cũ**. Hãy gắn tag theo **Git commit SHA** (ví dụ `sha-a1b2c3d`) hoặc **phiên bản** (`0.1.0`, `0.2.0`).

---

### B. Thực hành trên Lab `OrderFlow`

#### Bước 2.1: Tạo `.dockerignore`
Giúp Docker không copy rác (`target/`, `.git/`, `.env`) vào trong lúc build, làm chậm build và lộ secret.

Tạo file `.dockerignore` ở gốc repo `orderflow-api`:

```text
target/
.git/
.gitignore
.env
.env.*
*.log
.idea/
.vscode/
Dockerfile
docker-compose*.yml
README.md
```

#### Bước 2.2: Viết Multi-stage `Dockerfile`
Tạo file `Dockerfile` ở gốc repo `orderflow-api`:

```dockerfile
# ===== STAGE 1: BUILD =====
FROM eclipse-temurin:21-jdk AS builder
WORKDIR /app

# Copy Maven wrapper & pom.xml trước để tận dụng Docker layer cache
COPY mvnw .
COPY .mvn .mvn
COPY pom.xml .

# Đảm bảo quyền chạy cho mvnw và tải sẵn dependencies
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

# Copy source code và đóng gói file .jar (test sẽ do CI chạy ở bước riêng)
COPY src src
RUN ./mvnw package -DskipTests -B

# ===== STAGE 2: RUNTIME =====
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

# Cài curl để HEALTHCHECK gọi được /actuator/health
RUN apk add --no-cache curl

# Tạo user thường (non-root) để chạy ứng dụng an toàn hơn
RUN addgroup -S appgroup && adduser -S appuser -G appgroup

# Chỉ lấy duy nhất file .jar thành phẩm từ Stage 1
COPY --from=builder /app/target/*.jar app.jar
RUN chown appuser:appgroup app.jar

USER appuser
EXPOSE 8080

# Kiểm tra định kỳ xem Spring Boot đã sẵn sàng nhận request chưa
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
  CMD curl -fsS http://localhost:8080/actuator/health/readiness || exit 1

# MaxRAMPercentage=75.0 giúp JVM tự giới hạn RAM theo giới hạn của container/VPS
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
```

#### Bước 2.3: Viết `docker-compose.yml` và chạy thử trên máy cá nhân
Tạo file `docker-compose.yml` ở gốc repo `orderflow-api`:

```yaml
services:
  db:
    image: postgres:16-alpine
    container_name: orderflow-db-local
    restart: unless-stopped
    environment:
      POSTGRES_DB: orderflow
      POSTGRES_USER: ${DB_USERNAME}
      POSTGRES_PASSWORD: ${DB_PASSWORD}
    ports:
      - "5432:5432"
    volumes:
      - pg_data:/var/lib/postgresql/data
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U ${DB_USERNAME} -d orderflow"]
      interval: 10s
      timeout: 5s
      retries: 5

  app:
    build:
      context: .
      dockerfile: Dockerfile
    container_name: orderflow-app-local
    restart: unless-stopped
    depends_on:
      db:
        condition: service_healthy
    ports:
      - "8080:8080"
    env_file:
      - .env

volumes:
  pg_data:
```

Chạy thử ở local:

```powershell
# 1. Tạo file .env từ mẫu (trên Windows nhớ đặt DB_URL=jdbc:postgresql://db:5432/orderflow)
Copy-Item .env.example .env

# 2. Build và khởi chạy toàn bộ cụm
docker compose up -d --build

# 3. Đợi 20-30s rồi kiểm tra trạng thái (phải thấy cả db và app đều 'healthy')
docker compose ps
```

Test API và **kiểm chứng Volume giữ dữ liệu**:

```powershell
# Kiểm tra health
Invoke-RestMethod -Uri "http://localhost:8080/actuator/health"

# Tạo 1 đơn hàng
$body = @{
    customerName = "Nguyen Van A"
    productName  = "Ban phim co"
    quantity     = 2
    unitPrice    = 1200000
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/orders" -ContentType "application/json" -Body $body

# Xóa container app & db (CHÚ Ý: không dùng -v để giữ volume), rồi bật lại
docker compose down
docker compose up -d

# Đợi app healthy rồi gọi GET: đơn hàng vừa tạo vẫn còn nguyên!
Invoke-RestMethod -Uri "http://localhost:8080/api/orders"
```

#### Bước 2.4: Đẩy Image thủ công lên GHCR (GitHub Container Registry)
1. Trên GitHub Web: vào **Settings → Developer settings → Personal access tokens → Tokens (classic)** → Generate new token → tick quyền **`write:packages`** (gồm `read:packages`). Copy token lại.
2. Đăng nhập GHCR và push image bản `0.1.0`:

```powershell
# Chú ý: tên repo trong GHCR bắt buộc viết thường toàn bộ!
$env:CR_PAT = "PASTE_GITHUB_PAT_CUA_BAN_VAO_DAY"
echo $env:CR_PAT | docker login ghcr.io -u <USERNAME_CUA_BAN> --password-stdin

# Build image gắn tag 0.1.0 (nhớ viết thường username)
docker build -t ghcr.io/<username_viet_thuong>/orderflow-api:0.1.0 .

# Đẩy image lên kho GHCR
docker push ghcr.io/<username_viet_thuong>/orderflow-api:0.1.0
```

> Sau khi push, vào trang profile GitHub của bạn → tab **Packages** → bạn sẽ thấy gói `orderflow-api` kèm tag `0.1.0`. (Mặc định package mới tạo thường ở chế độ *Private*; bạn có thể giữ Private để thực hành login khi pull, hoặc vào *Package settings* đổi sang Public).

---

### C. Checkpoint & Lỗi thường gặp (Phần 2)

**Checkpoint:**
- [ ] `docker compose ps` hiển thị cả `db` và `app` đều ở trạng thái `(healthy)`.
- [ ] `docker compose down` rồi `docker compose up -d` không làm mất đơn hàng trong PostgreSQL.
- [ ] Image `ghcr.io/<username>/orderflow-api:0.1.0` đã xuất hiện trong tab **Packages** trên GitHub.

| Lỗi thường gặp | Nguyên nhân | Cách sửa |
| --- | --- | --- |
| App container báo `Connection to localhost:5432 refused` | Trong `.env` vẫn để `DB_URL=...localhost:5432...` | Đổi host trong `DB_URL` thành tên service Compose: `jdbc:postgresql://db:5432/orderflow` |
| Docker build lỗi `exec ./mvnw: no such file or directory` | File `mvnw` bị dính line-ending CRLF của Windows | Chuyển `mvnw` sang LF (dùng `.gitattributes` hoặc VS Code đổi `CRLF` góc dưới phải thành `LF`) rồi build lại |
| `docker push` báo `denied: permission_denied` | Token chưa có quyền `write:packages` hoặc tên image chứa chữ IN HOA | Tạo lại token có `write:packages`; viết thường toàn bộ `<username>` trong tên image GHCR |

---

## Phần 3: Deploy Thủ Công Lên VPS (Docker Compose + Reverse Proxy HTTPS)

### A. Kiến thức cốt lõi cho người mới

1. **Production Compose khác Local Compose ở 4 điểm sống còn:**
   - **Không build trên VPS:** File `docker-compose.prod.yml` dùng `image: ghcr.io/<user>/orderflow-api:${IMAGE_TAG}` thay vì `build: .`. Build Java bằng Maven trên VPS 1GB RAM rất dễ làm server bị treo (Out of Memory).
   - **Khóa chặt các port nội bộ:**
     - Container `db` **tuyệt đối không** khai báo `ports:` — chỉ container `app` trong cùng Docker network mới gọi được `db:5432`.
     - Container `app` chỉ bind `127.0.0.1:8080:8080` — chỉ Reverse Proxy trên cùng VPS mới gọi vào `127.0.0.1:8080` được, người ngoài không thể đi vòng qua cổng `8080` để né HTTPS.
   - **Giới hạn RAM & Xoay vòng Log (`log rotation`):** Không cấu hình `logging` thì sau vài tuần chạy, log JSON của Docker có thể ăn hết 100% ổ cứng VPS làm sập cả Database!
2. **Reverse Proxy & HTTPS với Caddy (hoặc Nginx):**
   - **Caddy** tự động làm 3 việc: nhận request từ Internet ở port `80`/`443` → tự động xin & gia hạn chứng chỉ SSL miễn phí từ **Let's Encrypt** → chuyển tiếp traffic vào `127.0.0.1:8080` (và tự thêm header `X-Forwarded-For`, `X-Forwarded-Proto`).
   - Cấu hình Caddy cho Spring Boot chỉ cần **5 dòng**, cực kỳ thân thiện cho người mới. *(Bên dưới cũng có kèm cấu hình Nginx + Certbot để bạn tham khảo thêm).*

---

### B. Thực hành trên Lab `OrderFlow`

#### Bước 3.1: Cài Docker trên VPS Ubuntu
SSH vào VPS bằng `ssh deploy@<VPS_IP>`, sau đó chạy:

```bash
# Cài Docker bằng script chính thức
curl -fsSL https://get.docker.com -o get-docker.sh
sudo sh get-docker.sh
rm get-docker.sh

# Cho phép user 'deploy' chạy lệnh docker mà không cần gõ sudo
sudo usermod -aG docker deploy
# Đăng xuất rồi SSH lại để nhận group mới:
exit
```

SSH lại (`ssh deploy@<VPS_IP>`) và kiểm tra: `docker --version` và `docker compose version`.

#### Bước 3.2: Tạo thư mục triển khai `/opt/orderflow` và file `.env` trên VPS

```bash
sudo mkdir -p /opt/orderflow
sudo chown deploy:deploy /opt/orderflow
cd /opt/orderflow
```

Tạo `/opt/orderflow/.env` trên VPS (đặt mật khẩu **mạnh và khác hoàn toàn** với mật khẩu local):

```bash
cat << 'EOF' > /opt/orderflow/.env
DB_URL=jdbc:postgresql://db:5432/orderflow
DB_USERNAME=orderflow_prod
DB_PASSWORD=HAY_DOI_THANH_MAT_KHAU_MANH_NHA_123!
JPA_DDL_AUTO=update
JPA_SHOW_SQL=false
EOF

# Khóa quyền file .env để chỉ user deploy đọc được
chmod 600 /opt/orderflow/.env
```

#### Bước 3.3: Tạo `docker-compose.prod.yml`
Bạn nên lưu file `docker-compose.prod.yml` này **trong repo Git** (để đồng bộ và tái sử dụng cho CD ở Phần 4), rồi copy lên `/opt/orderflow/docker-compose.prod.yml`:

```yaml
services:
  db:
    image: postgres:16-alpine
    container_name: orderflow-db
    restart: unless-stopped
    # KHÔNG khai báo 'ports' ở đây -> DB hoàn toàn ẩn khỏi Internet
    environment:
      POSTGRES_DB: orderflow
      POSTGRES_USER: ${DB_USERNAME}
      POSTGRES_PASSWORD: ${DB_PASSWORD}
    volumes:
      - pg_data_prod:/var/lib/postgresql/data
    mem_limit: 300m
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U ${DB_USERNAME} -d orderflow"]
      interval: 10s
      timeout: 5s
      retries: 5
    logging:
      driver: "json-file"
      options:
        max-size: "10m"
        max-file: "3"

  app:
    # Lấy IMAGE_TAG truyền từ bên ngoài (mặc định fallback 'latest' nếu chưa truyền)
    image: ghcr.io/<username_viet_thuong>/orderflow-api:${IMAGE_TAG:-latest}
    container_name: orderflow-app
    restart: unless-stopped
    depends_on:
      db:
        condition: service_healthy
    ports:
      # Chỉ bind 127.0.0.1 -> chỉ Reverse Proxy trên VPS gọi vào được
      - "127.0.0.1:8080:8080"
    env_file:
      - .env
    mem_limit: 512m
    logging:
      driver: "json-file"
      options:
        max-size: "10m"
        max-file: "5"

volumes:
  pg_data_prod:
```

#### Bước 3.4: Kéo Image `0.1.0` từ GHCR và chạy trên VPS

```bash
cd /opt/orderflow

# Đăng nhập GHCR trên VPS (dùng PAT có quyền read:packages hoặc write:packages)
echo "PASTE_PAT_CUA_BAN" | docker login ghcr.io -u <USERNAME_CUA_BAN> --password-stdin

# Chỉ định rõ tag 0.1.0 để kéo về và chạy
IMAGE_TAG=0.1.0 docker compose -f docker-compose.prod.yml pull
IMAGE_TAG=0.1.0 docker compose -f docker-compose.prod.yml up -d

# Theo dõi log khởi động và kiểm tra health
docker compose -f docker-compose.prod.yml logs -f app
```

Kiểm tra nội bộ trên VPS:

```bash
docker ps
curl -s http://127.0.0.1:8080/actuator/health
# Kỳ vọng: {"status":"UP","groups":["liveness","readiness"]}
```

#### Bước 3.5: Cài Caddy làm Reverse Proxy + Tự động bật HTTPS

```bash
# Cài Caddy chính thức trên Ubuntu
sudo apt install -y debian-keyring debian-archive-keyring apt-transport-https curl
curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/gpg.key' | sudo gpg --dearmor -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt' | sudo tee /etc/apt/sources.list.d/caddy-stable.list
sudo apt update
sudo apt install -y caddy
```

Sửa file `/etc/caddy/Caddyfile`:

```bash
sudo nano /etc/caddy/Caddyfile
```

Thay toàn bộ nội dung bằng 3 dòng (thay `<DOMAIN_CUA_BAN>` bằng domain thật hoặc `<VPS_IP_GACH_NGANG>.sslip.io`):

```caddyfile
<DOMAIN_CUA_BAN> {
    reverse_proxy 127.0.0.1:8080
}
```

Nạp lại Caddy và kiểm tra chứng chỉ SSL:

```bash
sudo systemctl reload caddy
sudo systemctl status caddy
```

Bây giờ từ **máy Windows cá nhân**, mở trình duyệt hoặc PowerShell gọi qua **HTTPS thật**:

```powershell
Invoke-RestMethod -Uri "https://<DOMAIN_CUA_BAN>/actuator/health"
```

<details>
<summary>Tham khảo thêm: Nếu bạn muốn dùng Nginx + Certbot thay cho Caddy</summary>

1. Cài Nginx & Certbot: `sudo apt install -y nginx certbot python3-certbot-nginx`
2. Tạo `/etc/nginx/sites-available/orderflow`:
```nginx
server {
    listen 80;
    server_name <DOMAIN_CUA_BAN>;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
```
3. Kích hoạt & xin SSL: `sudo ln -s /etc/nginx/sites-available/orderflow /etc/nginx/sites-enabled/ && sudo nginx -t && sudo systemctl reload nginx && sudo certbot --nginx -d <DOMAIN_CUA_BAN>`

</details>

#### Bước 3.6: Bài tập thực hành Update & Rollback thủ công (Cực quan trọng!)
1. Trên máy cá nhân, sửa nhẹ `OrderController` hoặc tạo build tag `0.2.0` (ví dụ đổi message hoặc thêm 1 field), chạy `docker build -t ghcr.io/<user>/orderflow-api:0.2.0 .` và `docker push`.
2. Trên VPS:
   ```bash
   cd /opt/orderflow
   IMAGE_TAG=0.2.0 docker compose -f docker-compose.prod.yml pull
   IMAGE_TAG=0.2.0 docker compose -f docker-compose.prod.yml up -d
   ```
3. Giả sử bản `0.2.0` bị lỗi, hãy thử **Rollback về `0.1.0` trong 5 giây**:
   ```bash
   IMAGE_TAG=0.1.0 docker compose -f docker-compose.prod.yml up -d
   ```
→ *Chúc mừng! Bạn vừa nắm trọn bản chất của Deploy & Rollback thủ công. Bây giờ ở Phần 4 ta mới tự động hóa đúng quy trình này.*

---

### C. Checkpoint & Lỗi thường gặp (Phần 3)

**Checkpoint:**
- [ ] Gọi `https://<DOMAIN_CUA_BAN>/actuator/health` từ Internet trả về `200 OK` với ổ khóa HTTPS hợp lệ.
- [ ] Tạo & đọc đơn hàng qua `https://<DOMAIN_CUA_BAN>/api/orders` thành công.
- [ ] Chạy `ss -tulpn` trên VPS: cổng `5432` **không** xuất hiện trên host, cổng `8080` chỉ listen ở `127.0.0.1:8080`, chỉ có `80`, `443`, `22` listen ở `0.0.0.0` / `::`.

| Lỗi thường gặp | Nguyên nhân | Cách sửa |
| --- | --- | --- |
| Caddy không xin được chứng chỉ SSL | Domain chưa trỏ đúng IP VPS, hoặc port `80`/`443` bị UFW/Cloud Security Group chặn | Kiểm tra `nslookup <domain>`, mở port `80` và `443` cả ở UFW lẫn Cloud Firewall, rồi `sudo systemctl restart caddy` |
| Truy cập `https://<domain>` báo `502 Bad Gateway` | Caddy chạy rồi nhưng container `app` chưa lên hoặc đã crash | Chạy `docker ps` và `docker compose -f docker-compose.prod.yml logs app` để xem lỗi Spring Boot |
| `docker pull` trên VPS báo `unauthorized` | Chưa `docker login ghcr.io` trên VPS hoặc PAT hết hạn | Chạy lại `docker login ghcr.io -u <user>` với PAT có quyền `read:packages` |

---

## Phần 4: Tự Động Hóa CI/CD Với GitHub Actions (Đích Đến Của Lộ Trình)

### A. Kiến thức cốt lõi cho người mới

#### 1. Phân biệt đúng 3 khái niệm
- **CI (Continuous Integration):** Mỗi lần bạn mở Pull Request hoặc push code → GitHub Actions tự động tải code, chạy unit test, thử build Docker image. Mục tiêu: **phát hiện code hỏng ngay lập tức trước khi gộp vào `main`**.
- **CD — Continuous Delivery:** Sau khi code đã vào `main`, pipeline tự động đóng gói Image, đẩy lên GHCR, sẵn sàng deploy (thường có bước bấm nút duyệt tay nếu lên Production).
- **CD — Continuous Deployment:** Toàn bộ quy trình từ merge `main` → build & push GHCR → SSH vào VPS deploy → chạy Smoke Test tự động 100% không cần thao tác tay.

#### 2. Toàn cảnh Pipeline chúng ta sẽ xây dựng

```mermaid
flowchart TD
    Dev["Dev tạo nhánh feat/... và mở Pull Request"] --> CI["CI Workflow: Chạy ./mvnw test & Build thử Docker"]
    CI -->|"Fail"| Block["Chặn Merge PR + Báo lỗi"]
    CI -->|"Pass"| Merge["Code Review & Merge vào main"]
    Merge --> BuildPush["CD Job 1: Build & Push Image lên GHCR (tag sha-xxxxxxx)"]
    BuildPush --> Deploy["CD Job 2: SSH vào VPS pull tag mới & up -d"]
    Deploy --> Health{"App Healthcheck trong 60s?"}
    Health -->|"Không khỏe"| Rollback["Auto-Rollback về PREVIOUS_TAG & Báo lỗi"]
    Health -->|"Khỏe"| Smoke["CD Job 3: Smoke Test HTTPS từ Internet"]
    Smoke --> Live["Hoàn tất phát hành phiên bản mới!"]
```

#### 3. Giải phẫu file YAML của GitHub Actions
Một workflow đặt trong `.github/workflows/*.yml` gồm các thành phần chính:
- **`on:`** Sự kiện kích hoạt (`pull_request`, `push`, `workflow_dispatch` để chạy tay khi cần).
- **`permissions:`** Quyền tối thiểu cấp cho `GITHUB_TOKEN` (ví dụ `packages: write` để đẩy image lên GHCR).
- **`jobs:`** Các khối công việc độc lập (mỗi job chạy trên 1 máy ảo Ubuntu sạch tinh gọi là `ubuntu-latest`).
- **`needs:`** Khai báo job B chỉ chạy sau khi job A thành công.
- **`steps:`** Các bước tuần tự trong 1 job — dùng `uses:` để gọi action có sẵn (như `actions/checkout@v4`) hoặc `run:` để chạy lệnh shell.
- **`secrets.*` & `environments:`** Lưu thông tin nhạy cảm (SSH private key, IP server) được mã hóa an toàn trên GitHub.

---

### B. Thực hành 4.1 — Xây dựng CI Pipeline (`.github/workflows/ci.yml`)

#### Bước 4.1.1: Tạo file `.github/workflows/ci.yml` trong repo `orderflow-api`

```yaml
name: CI - Test & Docker Build Check

on:
  pull_request:
    branches: [main]
  push:
    branches: [main]

jobs:
  test:
    name: Run Unit Tests
    runs-on: ubuntu-latest

    steps:
      - name: Checkout source code
        uses: actions/checkout@v4

      - name: Set up JDK 21 & Maven cache
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "21"
          cache: maven

      - name: Run Maven tests
        run: ./mvnw -B test

      - name: Upload test reports
        if: always()
        uses: actions/upload-artifact@v4
        with:
          name: surefire-reports
          path: target/surefire-reports/
          retention-days: 7

  docker-build-check:
    name: Verify Dockerfile Builds
    runs-on: ubuntu-latest
    needs: test

    steps:
      - name: Checkout source code
        uses: actions/checkout@v4

      - name: Set up Docker Buildx
        uses: docker/setup-buildx-action@v3

      - name: Build Docker image (no push)
        uses: docker/build-push-action@v6
        with:
          context: .
          push: false
          tags: orderflow-api:ci-check
          cache-from: type=gha
          cache-to: type=gha,mode=max
```

Commit & push file này lên nhánh `main` (lúc chưa bật rule chặn push) hoặc tạo PR để kích hoạt lần đầu.

#### Bước 4.1.2: Bật Branch Protection Rule cho nhánh `main`
Trên GitHub repo `orderflow-api`:
1. Vào **Settings → Branches → Add branch protection rule** (hoặc Rulesets).
2. Branch name pattern: `main`.
3. Tick chọn:
   - **Require a pull request before merging**
   - **Require status checks to pass before merging** → tìm và chọn 2 check: `Run Unit Tests` và `Verify Dockerfile Builds`.
4. Lưu lại.

#### Bước 4.1.3: Bài tập kiểm chứng CI chặn lỗi
1. Tạo nhánh mới: `git checkout -b test/break-ci`
2. Mở `OrderServiceTest.java`, cố tình sửa `"3000.00"` thành `"9999.00"`.
3. Commit, push và mở **Pull Request** vào `main`.
4. Quan sát trên giao diện PR: GitHub Actions chạy `Run Unit Tests`, báo đỏ ❌ và **khóa nút Merge**.
5. Sửa lại `"3000.00"`, commit & push lên chính nhánh đó → CI tự chạy lại, báo xanh ✅ và cho phép Merge! *(Sau khi hiểu cách hoạt động, có thể đóng/xóa PR thử nghiệm này).*

---

### C. Thực hành 4.2 — Xây dựng CD Pipeline (`.github/workflows/cd.yml`)

#### Bước 4.2.1: Tạo cặp SSH Key dành riêng cho GitHub Actions
Không dùng chung khóa cá nhân của bạn cho CI/CD (để dễ thu hồi nếu lộ). Trên máy cá nhân:

```powershell
ssh-keygen -t ed25519 -f $env:USERPROFILE\.ssh\github_orderflow_deploy -N '""' -C "github-actions-cd"
```

Lấy **Public Key** (`github_orderflow_deploy.pub`) và thêm vào cuối file `~/.ssh/authorized_keys` trên VPS (bên cạnh key cá nhân của bạn):

```bash
# Chạy trên VPS
nano ~/.ssh/authorized_keys
# Dán thêm 1 dòng chứa nội dung github_orderflow_deploy.pub rồi lưu lại
```

Lấy **Private Key** (`github_orderflow_deploy`) trên máy Windows để chuẩn bị nạp vào GitHub Secrets:

```powershell
Get-Content $env:USERPROFILE\.ssh\github_orderflow_deploy
```

#### Bước 4.2.2: Khai báo Environment & Secrets trên GitHub
Trên GitHub repo `orderflow-api`, vào **Settings → Environments → New environment**, đặt tên là `production` (nếu muốn học quy trình duyệt tay Continuous Delivery, có thể tick *Required reviewers* ở đây).

Thêm các **Environment Secrets** sau vào `production`:
| Tên Secret | Giá trị cần điền |
| --- | --- |
| `VPS_HOST` | IP VPS của bạn (ví dụ `34.120.10.5`) |
| `VPS_USER` | `deploy` |
| `VPS_SSH_KEY` | Toàn bộ nội dung Private Key `github_orderflow_deploy` (bao gồm cả dòng `-----BEGIN OPENSSH PRIVATE KEY-----` và `-----END OPENSSH PRIVATE KEY-----`) |
| `APP_URL` | URL HTTPS của bạn, không có `/` ở cuối (ví dụ `https://34-120-10-5.sslip.io`) |
| `GHCR_PAT` | GitHub PAT có quyền `read:packages` để VPS pull được image ngay cả khi package ở chế độ Private |

*(Lưu ý: Nếu dùng `docker-compose.prod.yml` trong repo, hãy nhớ commit bản `docker-compose.prod.yml` đã thay `<username_viet_thuong>` bằng GitHub username của bạn lên repo, đồng thời đảm bảo `/opt/orderflow/docker-compose.prod.yml` trên VPS khớp với nó).*

#### Bước 4.2.3: Tạo file `.github/workflows/cd.yml`

```yaml
name: CD - Build, Push & Deploy to VPS

on:
  push:
    branches: [main]
  workflow_dispatch: # Cho phép bấm nút chạy tay trên GitHub UI khi cần test

permissions:
  contents: read
  packages: write # Cấp quyền cho GITHUB_TOKEN đẩy image lên GHCR

env:
  REGISTRY: ghcr.io

jobs:
  build-and-push:
    name: Build & Push Image to GHCR
    runs-on: ubuntu-latest
    outputs:
      image_tag: ${{ steps.meta.outputs.tag }}

    steps:
      - name: Checkout source code
        uses: actions/checkout@v4

      - name: Set up JDK 21 & Maven cache
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "21"
          cache: maven

      - name: Run tests before packaging
        run: ./mvnw -B test

      - name: Compute image name & short SHA tag
        id: meta
        run: |
          IMAGE_NAME=$(echo "${{ github.repository }}" | tr '[:upper:]' '[:lower:]')
          SHORT_SHA=$(git rev-parse --short=7 HEAD)
          echo "image_name=${IMAGE_NAME}" >> "$GITHUB_OUTPUT"
          echo "tag=sha-${SHORT_SHA}" >> "$GITHUB_OUTPUT"

      - name: Log in to GHCR
        uses: docker/login-action@v3
        with:
          registry: ${{ env.REGISTRY }}
          username: ${{ github.actor }}
          password: ${{ secrets.GITHUB_TOKEN }}

      - name: Set up Docker Buildx
        uses: docker/setup-buildx-action@v3

      - name: Build and push Docker image
        uses: docker/build-push-action@v6
        with:
          context: .
          push: true
          tags: |
            ${{ env.REGISTRY }}/${{ steps.meta.outputs.image_name }}:${{ steps.meta.outputs.tag }}
            ${{ env.REGISTRY }}/${{ steps.meta.outputs.image_name }}:latest
          cache-from: type=gha
          cache-to: type=gha,mode=max

  deploy:
    name: Deploy to VPS with Auto-Rollback
    runs-on: ubuntu-latest
    needs: build-and-push
    environment: production

    steps:
      - name: Copy docker-compose.prod.yml to VPS
        uses: appleboy/scp-action@v0.1.7
        with:
          host: ${{ secrets.VPS_HOST }}
          username: ${{ secrets.VPS_USER }}
          key: ${{ secrets.VPS_SSH_KEY }}
          source: "docker-compose.prod.yml"
          target: "/opt/orderflow"

      - name: Deploy new image & rollback if unhealthy
        uses: appleboy/ssh-action@v1.2.0
        with:
          host: ${{ secrets.VPS_HOST }}
          username: ${{ secrets.VPS_USER }}
          key: ${{ secrets.VPS_SSH_KEY }}
          envs: NEW_TAG,GHCR_PAT,GHCR_USER
          script: |
            set -euo pipefail
            cd /opt/orderflow

            # Ghi nhớ tag đang chạy ổn định trước khi deploy
            PREVIOUS_TAG=""
            if [ -f .current_tag ]; then
              PREVIOUS_TAG=$(cat .current_tag)
            fi

            echo "Deploying NEW_TAG=${NEW_TAG} (previous=${PREVIOUS_TAG:-none})..."
            echo "$GHCR_PAT" | docker login ghcr.io -u "$GHCR_USER" --password-stdin

            IMAGE_TAG="$NEW_TAG" docker compose -f docker-compose.prod.yml pull app
            IMAGE_TAG="$NEW_TAG" docker compose -f docker-compose.prod.yml up -d --remove-orphans

            # Chờ tối đa 60s để app lên và trả 200 ở /actuator/health
            HEALTHY=false
            for i in $(seq 1 12); do
              if curl -fsS http://127.0.0.1:8080/actuator/health > /dev/null; then
                HEALTHY=true
                break
              fi
              echo "Waiting for app healthcheck ($i/12)..."
              sleep 5
            done

            if [ "$HEALTHY" = true ]; then
              echo "$NEW_TAG" > .current_tag
              docker image prune -f
              echo "Deploy succeeded with tag $NEW_TAG"
            else
              echo "Healthcheck FAILED! Attempting rollback..."
              if [ -n "$PREVIOUS_TAG" ]; then
                IMAGE_TAG="$PREVIOUS_TAG" docker compose -f docker-compose.prod.yml up -d --remove-orphans
                echo "Rolled back to $PREVIOUS_TAG"
              else
                echo "No PREVIOUS_TAG found to rollback."
              fi
              exit 1
            fi
        env:
          NEW_TAG: ${{ needs.build-and-push.outputs.image_tag }}
          GHCR_PAT: ${{ secrets.GHCR_PAT }}
          GHCR_USER: ${{ github.actor }}

  smoke-test:
    name: Smoke Test Public HTTPS Endpoint
    runs-on: ubuntu-latest
    needs: deploy

    steps:
      - name: Verify public HTTPS health & API
        run: |
          echo "Testing ${{ secrets.APP_URL }}/actuator/health ..."
          curl -fsS "${{ secrets.APP_URL }}/actuator/health"
          echo ""
          curl -fsS "${{ secrets.APP_URL }}/api/orders" > /dev/null
          echo "Smoke test passed!"
```

---

### D. Thực hành 4.3 — Diễn tập End-to-End (2 kịch bản thực chiến)

#### Kịch bản 1: Phát hành tính năng mới từ A đến Z
1. Từ `main`, tạo nhánh `feat/add-info-endpoint`.
2. Thêm vào `OrderController` một endpoint `GET /api/orders/ping` trả về `"OrderFlow v2 - Live from CI/CD"`.
3. Push nhánh, mở Pull Request → đợi **CI** chạy xanh → bấm **Merge pull request**.
4. Vào tab **Actions** xem workflow **CD** chạy qua 3 chặng: `Build & Push Image to GHCR` → `Deploy to VPS` → `Smoke Test Public HTTPS Endpoint`.
5. Mở trình duyệt gọi `https://<DOMAIN_CUA_BAN>/api/orders/ping` → nhận kết quả mới ngay lập tức mà bạn không hề SSH vào VPS!

#### Kịch bản 2: Diễn tập lỗi khởi động & Auto-Rollback
1. Tạo nhánh `test/bad-config`, sửa tạm `application.yml` thêm 1 cấu hình gây crash khi Spring Boot khởi động (hoặc ném exception trong `@PostConstruct` của 1 bean test), tạo PR → Merge (lúc này unit test vẫn pass nếu không load context, nhưng app container sẽ không start nổi).
2. Vào tab **Actions** theo dõi job `Deploy to VPS`:
   - `docker compose up -d` chạy bản mới → vòng lặp healthcheck chờ 60s thấy fail → tự kích hoạt nhánh `Attempting rollback...` → bật lại `PREVIOUS_TAG` và báo đỏ job để bạn biết bản mới hỏng.
3. Gọi `https://<DOMAIN_CUA_BAN>/actuator/health` → hệ thống vẫn sống khỏe ở bản cũ trước đó!
4. *(Nhớ tạo PR revert lại thay đổi hỏng để `main` sạch sẽ).*

---

### E. Checkpoint & Lỗi thường gặp (Phần 4)

**Checkpoint:**
- [ ] Nhánh `main` không cho push trực tiếp; PR phải pass `ci.yml` mới merge được.
- [ ] Merge PR vào `main` tự động sinh image tag `sha-xxxxxxx` trên GHCR, deploy lên VPS và pass `smoke-test`.
- [ ] Đã tự tay thử kịch bản app khởi động lỗi và thấy script tự rollback về `.current_tag`.

| Lỗi thường gặp | Nguyên nhân | Cách sửa |
| --- | --- | --- |
| `push` lên GHCR bị lỗi `permission_denied` | Thiếu `permissions: packages: write` trong `cd.yml` | Thêm `permissions: contents: read` và `packages: write` ở đầu `cd.yml` |
| `appleboy/ssh-action` báo `ssh: unable to authenticate` / `handshake failed` | Copy thiếu dòng `BEGIN/END` trong Secret `VPS_SSH_KEY`, hoặc quên dán `.pub` key vào `~/.ssh/authorized_keys` trên VPS | Kiểm tra lại Secret `VPS_SSH_KEY` giữ nguyên xuống dòng, và thử `ssh -i ~/.ssh/github_orderflow_deploy deploy@<VPS_IP>` từ máy cá nhân |
| `scp-action` copy file vào sai chỗ | Đường dẫn `target` không tồn tại hoặc không có quyền ghi | Đảm bảo thư mục `/opt/orderflow` đã tồn tại và thuộc quyền `deploy:deploy` |
| Healthcheck bị timeout dù app chạy bình thường | App Spring Boot trên VPS nhỏ khởi động mất hơn 60s hoặc `curl` chưa cài trên VPS | Tăng số lần lặp `seq 1 24` (120s) và chắc chắn VPS đã cài `curl` (`sudo apt install -y curl`) |

---

## Phần Kết: Lịch Học Gợi Ý (14 Ngày Thực Chiến) & Checklist Tổng Kết

### Lịch học gợi ý (1.5–2 tiếng / ngày)

| Ngày | Nội dung thực hành | Kết quả đạt được |
| --- | --- | --- |
| **Ngày 1–2** | **Phần 0:** Tạo repo `orderflow-api`, code 3 API + Test, `.env.example`, đẩy GitHub | Repo sạch, chạy `mvnw test` xanh ở local |
| **Ngày 3–4** | **Phần 1:** Tạo SSH key, thuê/dựng VPS, tạo user `deploy`, khóa mật khẩu SSH, bật UFW, gắn DNS (`sslip.io`/domain) | SSH không cần pass, firewall chuẩn, DNS phân giải đúng |
| **Ngày 5–7** | **Phần 2:** Viết `.dockerignore`, Multi-stage `Dockerfile`, `docker-compose.yml`, test Volume, đẩy tay image `0.1.0` lên GHCR | Chạy full cụm Docker ở local, có image trên GitHub Packages |
| **Ngày 8–10** | **Phần 3:** Cài Docker & Caddy trên VPS, chạy `docker-compose.prod.yml`, mở HTTPS công khai, diễn tập update & rollback bằng tay | Có link API `https://...` thật chạy ngoài Internet |
| **Ngày 11–12** | **Phần 4 (CI):** Viết `.github/workflows/ci.yml`, bật Branch Protection cho `main`, thử làm fail test để thấy CI chặn PR | Pipeline CI tự test & kiểm tra Dockerfile hoạt động chuẩn |
| **Ngày 13–14** | **Phần 4 (CD):** Nạp Secrets, viết `.github/workflows/cd.yml` kèm Auto-Rollback & Smoke Test, diễn tập đủ 2 kịch bản End-to-End | Merge code là tự lên Production HTTPS hoàn toàn tự động |

### Checklist tự đánh giá năng lực sau khi hoàn thành Lab
- [ ] Biết dùng Linux terminal cơ bản, phân quyền SSH key, tạo user không phải `root`, cấu hình Firewall UFW.
- [ ] Hiểu rõ sự khác nhau giữa `localhost` (`127.0.0.1`), `0.0.0.0`, mạng nội bộ Docker và IP Public.
- [ ] Tự viết được Multi-stage `Dockerfile` (có layer caching, non-root user, `HEALTHCHECK`) và phân biệt `docker-compose` cho local vs production.
- [ ] Biết gắn tag Image theo version/SHA, đẩy lên GHCR và tuyệt đối không để lộ port Database ra ngoài Internet.
- [ ] Biết dùng Reverse Proxy (Caddy/Nginx) để cấp chứng chỉ HTTPS miễn phí và trỏ domain về app.
- [ ] Tự cấu hình được GitHub Actions **CI** (chạy test + build Docker check + Branch Protection) và **CD** (build/push GHCR → SSH deploy → kiểm tra health → tự động rollback nếu lỗi → smoke test).

> *Ghi chú định hướng:* Khi đã tự làm trơn tru toàn bộ lộ trình từ Phần 0 đến Phần 4 trên Lab `OrderFlow` này, bạn đã nắm chắc nền tảng cốt lõi về **Deploy và CI/CD**. Lúc đó bạn mới nên mở rộng tiếp sang Logging/Monitoring (Prometheus, Grafana), Terraform (IaC) hoặc Kubernetes tùy nhu cầu công việc.
